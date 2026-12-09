-- =============================================================
-- 20261209_01 处方明细支持单独设置连用天数
-- -------------------------------------------------------------
-- 背景：一次就诊常同时开几种药，疗程不一样（如抗生素 5 天、
--       营养支持 15 天）。原先天数只在处方上（cat_prescription.days），
--       所有药被迫共用一个窗口，短疗程的药会多出打卡任务。
-- 方案：明细加 days，空值表示沿用处方天数，老数据零迁移。
-- 幂等：先查 information_schema 再决定是否 ALTER。
-- =============================================================

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_prescription_item'
       AND COLUMN_NAME = 'days'
);

SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_prescription_item` ADD COLUMN `days` int DEFAULT NULL COMMENT ''本药连用天数（NULL=按处方天数）'' AFTER `time_periods`',
    'SELECT 1');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
