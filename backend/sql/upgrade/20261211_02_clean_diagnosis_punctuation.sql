-- 只清「纯空白」的历史脏值（半角/全角空格、制表符、换行）。
-- 标点（逗号/顿号/分号）一律不动：用户只输了一串逗号，那也是他的输入，要原样保留、原样显示。
-- 说明：2026-12-11 已执行过一版，当时把标点也当空，清掉了诊断 229 的「，，」；现按需求改回只清空白。
-- 幂等：重复执行不会有行被命中。
-- 注意：MySQL 比较 varchar 会忽略尾部空格，`<> ''` 会把单个空格当成空串排除，所以用 length() > 0 判非空。

UPDATE cat_diagnosis
   SET medical_advice = ''
 WHERE medical_advice IS NOT NULL
   AND length(medical_advice) > 0
   AND medical_advice REGEXP '^[[:space:]]+$';

UPDATE cat_diagnosis
   SET symptoms = ''
 WHERE symptoms IS NOT NULL
   AND length(symptoms) > 0
   AND symptoms REGEXP '^[[:space:]]+$';

UPDATE cat_diagnosis
   SET diagnosis_result = ''
 WHERE diagnosis_result IS NOT NULL
   AND length(diagnosis_result) > 0
   AND diagnosis_result REGEXP '^[[:space:]]+$';
