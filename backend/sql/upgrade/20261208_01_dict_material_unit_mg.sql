-- ============================================================
-- 变更：计量单位字典 material_unit 增加 mg（毫克）
-- 影响表：sys_dict_data（只插不改）
-- 可回滚：是（见文末）
-- 作者/日期：workbuddy / 2026-12-08
-- 说明：
--   1) 猫开药按毫克计量（规格常写成 0.075mg×10瓶/盒、12.5mg/片），
--      原单位只有 kg/g/ml/L 与 片支瓶盒 等，没有 mg，开药时口径对不上。
--   2) 只补字典项，不改任何物资/检查项目数据，已有物资的单位保持不变。
--   3) dict_sort=18 排在 L 之后，不影响现有下拉顺序。
--   4) 幂等：先按 (dict_type, dict_value) 判断，重复执行不重复插入。
-- ============================================================

USE cat_rescue;

INSERT INTO `sys_dict_data` (`dict_sort`, `dict_label`, `dict_value`, `dict_type`, `css_class`, `list_class`, `is_default`, `status`, `create_by`, `create_time`, `remark`)
SELECT 18, 'mg', 'mg', 'material_unit', NULL, NULL, 'N', '0', 'admin', NOW(), '毫克：猫咪用药按毫克计量'
  FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM `sys_dict_data` WHERE `dict_type` = 'material_unit' AND `dict_value` = 'mg');

-- 执行后需要清缓存，否则页面还是旧下拉：
--   redis-cli --scan --pattern 'sys_dict:*' | xargs -r redis-cli del
--
-- 回滚：
--   DELETE FROM sys_dict_data WHERE dict_type = 'material_unit' AND dict_value = 'mg';
--   （仅在没有物资/检查项目正在使用该单位时才可删）
