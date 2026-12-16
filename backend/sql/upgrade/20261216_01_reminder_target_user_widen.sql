-- =============================================================
-- 20261216_01 提醒收件人字段加宽
-- -------------------------------------------------------------
-- 背景：用药提醒按「猫所在病房的授权人员 + 岗位医生」拼接收件人，
--       一个病房可以授权多人，拼出来超过 64 字符，写 cat_reminder 直接报
--       Data too long for column 'target_user'，把打卡/保存诊断的事务一起拖挂。
-- 方案：target_user 从 varchar(64) 扩到 varchar(512)，容纳多人登录名。
-- 幂等：当前长度已 >= 512 时跳过。
-- =============================================================

SET @len := (
    SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'cat_reminder'
       AND COLUMN_NAME = 'target_user'
);
SET @ddl := IF(@len IS NOT NULL AND @len < 512,
    'ALTER TABLE `cat_reminder` MODIFY COLUMN `target_user` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT '''' COMMENT ''目标用户（为空则全员）''',
    'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
