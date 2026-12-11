-- ============================================================================
-- 20261211_01  清理「诊断里的药已经删光、处方还在跑」的历史残留
-- ----------------------------------------------------------------------------
-- 背景：改诊断时把用药全部删掉，旧代码仍会拿库里原处方重新展开一遍，
--       等于把刚删掉的药又补了回来，用药记录里就一直留着这些药。
--       线上处方 49（诊断 158 / 猫咪 180）就是这个状态：诊断明细只剩「体重体温」，
--       处方仍是进行中，2026-12-11 09:55 又展开出 14 条用药记录。
-- 做法：把「挂在进行中诊断上、诊断明细里已经没有药品行」的处方停用，
--       并撤掉这些处方下尚未打卡的用药明细；已经打过卡的记录当历史保留。
-- 幂等：只处理 status='0' 的处方，跑过一次后不会再命中。
-- ============================================================================

-- 1) 先写留痕（必须赶在改 status 之前，改完就匹配不到 status='0' 了）
insert into cat_prescription_log (prescription_id, cat_id, action, detail, operator, oper_time)
select p.prescription_id, p.cat_id, '清空',
       '诊断里的用药已被删光，处方自动停用；未打卡的用药记录已撤掉（已完成的打卡记录保留）',
       '系统修复', sysdate()
  from cat_prescription p
 where p.del_flag = '0'
   and p.status = '0'
   and p.diagnosis_id is not null
   and not exists (select 1 from cat_diagnosis_item i
                    where i.diagnosis_id = p.diagnosis_id and i.item_type = '2');

-- 2) 撤掉未打卡的用药明细（同一个猫咪同一天同一时段已打过卡的，一律不动）
update cat_medication m
  join cat_prescription p on p.prescription_id = m.prescription_id
   set m.del_flag = '2'
 where p.del_flag = '0'
   and p.status = '0'
   and p.diagnosis_id is not null
   and m.del_flag = '0'
   and not exists (select 1 from cat_diagnosis_item i
                    where i.diagnosis_id = p.diagnosis_id and i.item_type = '2')
   and not exists (select 1 from cat_medication_exec e
                    where e.cat_id = m.cat_id
                      and e.use_date = m.use_date
                      and e.time_period = m.time_period
                      and e.status = '1');

-- 3) 停用这些处方
update cat_prescription p
   set p.status = '1', p.update_by = '系统修复', p.update_time = sysdate()
 where p.del_flag = '0'
   and p.status = '0'
   and p.diagnosis_id is not null
   and not exists (select 1 from cat_diagnosis_item i
                    where i.diagnosis_id = p.diagnosis_id and i.item_type = '2');
