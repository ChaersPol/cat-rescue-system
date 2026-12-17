-- =============================================================
-- 20261217_02 用药库存改为「每天打卡时扣」的历史数据迁移（只执行一次）
-- -------------------------------------------------------------
-- 规则：
--   1. 历史诊断开单时只按「数量」扣过一次库存（每次量，不是整疗程）；
--   2. 改成：开单不扣库存，助理每天完成打卡时按每条用药的每次用量扣一次；
--   3. 本次迁移把历史数据对齐到新规则：
--      - 给处方/用药补上物资与每次用量；
--      - 把原开单时一次性扣的用药库存冲平（以后改诊断不会把已打卡的退回来）；
--      - 已完成的打卡按每条用药的每次用量补出库；
--      - 未完成的打卡不扣（等之后打卡时再扣）。
-- 执行前先跑 20261217_01_prescription_item_material.sql 建列。
-- =============================================================

START TRANSACTION;

-- 1) 处方明细补物资与每次用量（诊断明细里的数量 = 每次用量）
UPDATE cat_prescription_item pi
JOIN cat_prescription p ON p.prescription_id = pi.prescription_id
JOIN cat_diagnosis_item di ON di.diagnosis_id = p.diagnosis_id
  AND di.item_type = '2' AND di.item_name = pi.drug_name AND di.material_id IS NOT NULL
JOIN cat_material mat ON mat.material_id = di.material_id
SET pi.material_id = di.material_id,
    pi.material_name = mat.material_name,
    pi.stock_qty = di.quantity
WHERE pi.material_id IS NULL;

-- 2) 处方展开的历史用药行补物资与每次用量
UPDATE cat_medication med
JOIN cat_prescription p ON p.prescription_id = med.prescription_id
JOIN cat_diagnosis_item di ON di.diagnosis_id = p.diagnosis_id
  AND di.item_type = '2' AND di.item_name = med.drug_name AND di.material_id IS NOT NULL
JOIN cat_material mat ON mat.material_id = di.material_id
SET med.material_id = di.material_id,
    med.material_name = mat.material_name,
    med.stock_qty = di.quantity
WHERE med.source_type = '2' AND med.del_flag = '0' AND med.material_id IS NULL;

-- 3) 手动录入的批量用药：同猫、同药、同物资的每次用量补齐（原来只有第一行有）
--    只补常规每次用量（≤100）；历史上有个别按「整批总量」填的大数（如 3000mg），
--    按每天乘开会重复扣很多倍，这类保持原样（原来只扣那一次的总量）。
UPDATE cat_medication med
JOIN (
    SELECT cat_id, drug_name, material_id, MAX(stock_qty) AS qty
    FROM cat_medication
    WHERE del_flag = '0' AND source_type = '1' AND material_id IS NOT NULL AND stock_qty IS NOT NULL
    GROUP BY cat_id, drug_name, material_id
    HAVING MAX(stock_qty) <= 100
) t ON t.cat_id = med.cat_id AND t.drug_name = med.drug_name AND t.material_id = med.material_id
SET med.stock_qty = t.qty
WHERE med.del_flag = '0' AND med.source_type = '1' AND med.material_id IS NOT NULL AND med.stock_qty IS NULL;

-- 4) 旧的手动用药出库记录（ref_type=1）归到打卡口径 ref_type=4，按每条用药核对
UPDATE cat_stock_record SET ref_type = '4' WHERE ref_type = '1';

-- 5) 原开单时一次性扣的用药库存按净值冲平（只处理有处方的诊断用药项）
CREATE TEMPORARY TABLE tmp_diag_deferred (
    diagnosis_id bigint NOT NULL,
    material_id bigint NOT NULL,
    PRIMARY KEY (diagnosis_id, material_id)
);
INSERT IGNORE INTO tmp_diag_deferred
SELECT DISTINCT p.diagnosis_id, di.material_id
FROM cat_diagnosis p
JOIN cat_diagnosis_item di ON di.diagnosis_id = p.diagnosis_id
  AND di.item_type = '2' AND di.material_id IS NOT NULL
JOIN cat_prescription pr ON pr.diagnosis_id = p.diagnosis_id AND pr.del_flag = '0'
JOIN cat_prescription_item pi ON pi.prescription_id = pr.prescription_id AND pi.drug_name = di.item_name;

CREATE TEMPORARY TABLE tmp_diag_net AS
SELECT d.diagnosis_id, d.material_id,
       SUM(CASE WHEN r.record_type = '2' THEN r.quantity ELSE -r.quantity END) AS net
FROM tmp_diag_deferred d
JOIN cat_stock_record r ON r.diagnosis_id = d.diagnosis_id
  AND r.material_id = d.material_id AND r.source_type = '2'
GROUP BY d.diagnosis_id, d.material_id
HAVING net <> 0;

INSERT INTO cat_stock_record
    (material_id, record_type, quantity, record_date, purpose, operator, remark,
     source_type, diagnosis_id, cat_id, create_time)
SELECT n.material_id,
       IF(n.net > 0, '1', '2'),
       ABS(n.net),
       NOW(),
       '改用打卡扣库存：原开单出库冲平',
       'system',
       CONCAT('诊断单#', n.diagnosis_id, ' 用药库存改为打卡时扣'),
       '2',
       n.diagnosis_id,
       dg.cat_id,
       NOW()
FROM tmp_diag_net n
JOIN cat_diagnosis dg ON dg.diagnosis_id = n.diagnosis_id;

UPDATE cat_material mat
JOIN (SELECT material_id, SUM(net) AS delta FROM tmp_diag_net GROUP BY material_id) t
  ON t.material_id = mat.material_id
SET mat.stock = IFNULL(mat.stock, 0) + t.delta;

-- 6) 已完成打卡的用药行，按每条用药的每次用量补出库；未完成的不扣
CREATE TEMPORARY TABLE tmp_ref_net AS
SELECT ref_id AS medication_id, material_id,
       SUM(CASE WHEN record_type = '2' THEN quantity ELSE -quantity END) AS net
FROM cat_stock_record
WHERE ref_type = '4'
GROUP BY ref_id, material_id;

CREATE TEMPORARY TABLE tmp_med_desired AS
SELECT m.medication_id, m.cat_id, m.material_id, m.source_type, m.use_date, m.drug_name,
       m.stock_qty AS desired,
       IFNULL(n.net, 0) AS existing,
       CASE WHEN EXISTS (
           SELECT 1 FROM cat_medication_exec e
           WHERE e.cat_id = m.cat_id AND e.use_date = m.use_date
             AND IFNULL(e.time_period, '') = IFNULL(m.time_period, '')
             AND e.status = '1'
       ) THEN m.stock_qty ELSE 0 END AS target
FROM cat_medication m
LEFT JOIN tmp_ref_net n ON n.medication_id = m.medication_id AND n.material_id = m.material_id
WHERE m.del_flag = '0' AND m.material_id IS NOT NULL AND m.stock_qty IS NOT NULL AND m.stock_qty > 0;

CREATE TEMPORARY TABLE tmp_med_adjust AS
SELECT medication_id, cat_id, material_id, source_type, use_date, drug_name,
       (target - existing) AS diff
FROM tmp_med_desired
WHERE target <> existing;

INSERT INTO cat_stock_record
    (material_id, record_type, quantity, record_date, purpose, operator, remark,
     source_type, ref_type, ref_id, cat_id, create_time)
SELECT a.material_id,
       IF(a.diff > 0, '2', '1'),
       ABS(a.diff),
       a.use_date,
       IF(a.diff > 0, CONCAT('用药打卡消耗：', a.drug_name), CONCAT('用药打卡调整冲销：', a.drug_name)),
       'system',
       CONCAT('20261217用药打卡库存迁移 用药记录#', a.medication_id),
       a.source_type,
       '4',
       a.medication_id,
       a.cat_id,
       NOW()
FROM tmp_med_adjust a;

UPDATE cat_material mat
JOIN (SELECT material_id, SUM(diff) AS delta FROM tmp_med_adjust GROUP BY material_id) t
  ON t.material_id = mat.material_id
SET mat.stock = IFNULL(mat.stock, 0) - t.delta;

DROP TEMPORARY TABLE IF EXISTS tmp_med_adjust;
DROP TEMPORARY TABLE IF EXISTS tmp_med_desired;
DROP TEMPORARY TABLE IF EXISTS tmp_ref_net;
DROP TEMPORARY TABLE IF EXISTS tmp_diag_net;
DROP TEMPORARY TABLE IF EXISTS tmp_diag_deferred;

COMMIT;
