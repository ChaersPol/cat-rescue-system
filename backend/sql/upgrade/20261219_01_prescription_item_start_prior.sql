-- 每味药可单独设置开始日期；复诊沿用旧药时记录续方前原疗程天数
-- start_date：明细开始用药日期，NULL 表示跟随处方 cat_prescription.start_date
-- prior_days：续方前原疗程总天数，NULL 表示普通新开药；费用只按 days - prior_days 计算
ALTER TABLE cat_prescription_item
    ADD COLUMN start_date DATE NULL COMMENT '本味药开始日期（NULL 跟随处方开始日期）' AFTER interval_days,
    ADD COLUMN prior_days INT NULL COMMENT '续方前原疗程总天数（NULL 非续方）' AFTER start_date;
