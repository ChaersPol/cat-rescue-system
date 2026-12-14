-- =============================================================
-- 20261214_02 用药疗程结束提醒 / 新开用药提醒
-- -------------------------------------------------------------
-- 背景：医生按疗程开药，最后一天喂完就没有记录了。助理和医生都不会
--       自动知道「该看效果、决定停药还是续药」，容易漏复诊。
-- 方案：
--   1) 提醒表加处理状态（0待处理 1已联系医生 2忽略）+ 结论 + 处理人时间，
--      未处理前一直留在列表里，能回看复查结论；
--   2) 提醒类型字典补「用药」。
-- 幂等：列/字典先查再插。
-- =============================================================

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_reminder'
       AND COLUMN_NAME = 'handle_status'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_reminder` ADD COLUMN `handle_status` char(1) DEFAULT NULL COMMENT ''处理状态（NULL或0待处理 1已联系医生 2忽略）'' AFTER `target_user`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_reminder'
       AND COLUMN_NAME = 'handle_note'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_reminder` ADD COLUMN `handle_note` varchar(500) DEFAULT '''' COMMENT ''处理结论（如是否停药、复查结果）'' AFTER `handle_status`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_reminder'
       AND COLUMN_NAME = 'handle_by'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_reminder` ADD COLUMN `handle_by` varchar(64) DEFAULT '''' COMMENT ''处理人'' AFTER `handle_note`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_reminder'
       AND COLUMN_NAME = 'handle_time'
);
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE `cat_reminder` ADD COLUMN `handle_time` datetime DEFAULT NULL COMMENT ''处理时间'' AFTER `handle_by`',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 提醒类型字典补「用药」
INSERT INTO sys_dict_data (dict_sort, dict_label, dict_value, dict_type, css_class, list_class, is_default, status, create_by, create_time, remark)
SELECT 7, '用药', '用药', 'cat_reminder_type', '', 'success', 'N', '0', 'admin', now(), ''
  FROM DUAL
 WHERE NOT EXISTS (
    SELECT 1 FROM sys_dict_data WHERE dict_type = 'cat_reminder_type' AND dict_value = '用药'
 );
