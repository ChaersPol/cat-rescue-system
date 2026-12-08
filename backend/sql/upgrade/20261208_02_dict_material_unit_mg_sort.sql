-- =============================================================
-- 20261208_02 单位字典 material_unit：mg 调到 g 之后
-- -------------------------------------------------------------
-- 背景：20261208_01 新增 mg 时 dict_sort=18，排在 L 之后，
--       与 kg/g/ml/L 的重量-体积序列割裂。这里重排为：
--       kg(14) -> g(15) -> mg(16) -> ml(17) -> L(18)
-- 幂等：全部按 dict_type + dict_value 定位，不依赖当前 sort 值，
--       重复执行结果一致。
-- =============================================================

UPDATE `sys_dict_data` SET `dict_sort` = 16
 WHERE `dict_type` = 'material_unit' AND `dict_value` = 'mg';

UPDATE `sys_dict_data` SET `dict_sort` = 17
 WHERE `dict_type` = 'material_unit' AND `dict_value` = 'ml';

UPDATE `sys_dict_data` SET `dict_sort` = 18
 WHERE `dict_type` = 'material_unit' AND `dict_value` = 'L';
