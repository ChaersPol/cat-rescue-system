-- =============================================================
-- 20261217_01 处方明细带上物资与每次用量
-- -------------------------------------------------------------
-- 背景：用药库存改成「每天打卡完成时扣」。
--       开处方时把关联物资和每次用量（诊断明细里的数量）一起带到每条用药记录上，
--       助理点完成打卡时按这个数量出库、撤回时冲销。
-- 幂等：逐列查 information_schema 再决定是否 ALTER。
-- =============================================================

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_prescription_item'
       AND COLUMN_NAME = 'material_id'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_prescription_item` ADD COLUMN `material_id` bigint DEFAULT NULL COMMENT ''关联物资id（打卡时扣库存）'' AFTER `sort`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_prescription_item'
       AND COLUMN_NAME = 'material_name'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_prescription_item` ADD COLUMN `material_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT ''物资名称快照'' AFTER `material_id`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_prescription_item'
       AND COLUMN_NAME = 'stock_qty'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_prescription_item` ADD COLUMN `stock_qty` decimal(12,2) DEFAULT NULL COMMENT ''每次用量（库存单位，每次打卡扣一次）'' AFTER `material_name`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
