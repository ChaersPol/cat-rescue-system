-- =============================================================
-- 20261214_01 处方明细支持「每 N 天一次」的用药间隔
-- -------------------------------------------------------------
-- 背景：有些药不是每天吃，而是每 2 天 / 每 3 天 / 自定义 N 天一次。
--       原来只能按「天 × 时段」逐天生成用药记录，助理天天有打卡任务。
-- 方案：明细加 interval_days，1 表示每天（默认，老数据行为不变），
--       N 表示每 N 天一个用药日；用药日当天仍按 time_periods 打卡。
-- 幂等：先查 information_schema 再决定是否 ALTER。
-- =============================================================

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_prescription_item'
       AND COLUMN_NAME = 'interval_days'
);

SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_prescription_item` ADD COLUMN `interval_days` int DEFAULT 1 COMMENT ''用药间隔天数（1=每天，2=每2天一次）'' AFTER `days`',
    'SELECT 1');

PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
