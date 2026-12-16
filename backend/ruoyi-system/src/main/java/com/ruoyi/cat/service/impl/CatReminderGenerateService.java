package com.ruoyi.cat.service.impl;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.ruoyi.cat.domain.CatDeworm;
import com.ruoyi.cat.domain.CatConfig;
import com.ruoyi.cat.domain.CatMaterial;
import com.ruoyi.cat.domain.CatProfile;
import com.ruoyi.cat.domain.CatReferral;
import com.ruoyi.cat.domain.CatReminder;
import com.ruoyi.cat.domain.CatVaccine;
import com.ruoyi.cat.domain.CatVisit;
import com.ruoyi.cat.mapper.CatDewormMapper;
import com.ruoyi.cat.mapper.CatConfigMapper;
import com.ruoyi.cat.mapper.CatMaterialMapper;
import com.ruoyi.cat.mapper.CatProfileMapper;
import com.ruoyi.cat.mapper.CatReferralMapper;
import com.ruoyi.cat.mapper.CatReminderMapper;
import com.ruoyi.cat.mapper.CatVaccineMapper;
import com.ruoyi.cat.mapper.CatVisitMapper;
import com.ruoyi.cat.util.CatAgeUtils;

/**
 * 提醒生成服务
 * 扫描疫苗、驱虫、回访、库存、转诊接回，生成到期提醒
 * 同一业务对象（catId + 类型 + 内容）只要存在未处理提醒，就不重复生成
 *
 * @author ruoyi
 */
@Service
public class CatReminderGenerateService
{
    @Autowired
    private CatVaccineMapper catVaccineMapper;
    @Autowired
    private CatDewormMapper catDewormMapper;
    @Autowired
    private CatVisitMapper catVisitMapper;
    @Autowired
    private CatMaterialMapper catMaterialMapper;
    @Autowired
    private CatProfileMapper catProfileMapper;
    @Autowired
    private CatReminderMapper catReminderMapper;
    @Autowired
    private CatReferralMapper catReferralMapper;
    @Autowired
    private CatConfigMapper catConfigMapper;
    @Autowired
    private CatMedicationCourseService medicationCourseService;

    /** target_user 列宽 512，留点余量按 500 截断，避免收件人超长写库失败 */
    private static final int MAX_TARGET_USER_LEN = 500;

    private static final Logger log = LoggerFactory.getLogger(CatReminderGenerateService.class);

    /** 疫苗/驱虫到期提醒：默认提前 7 天开始提醒 */
    private static final String KEY_ADVANCE = "reminder.advance.days";
    /** 疫苗/驱虫到期提醒：默认过期后 7 天内仍提醒 */
    private static final String KEY_OVERDUE = "reminder.overdue.days";
    /** 外送医院待接回：默认超过 7 天提醒 */
    private static final String KEY_REFERRAL = "referral.pending.days";
    /** 老龄猫关注：默认满 7 岁提醒一次 */
    private static final String KEY_SENIOR_YEARS = "reminder.senior.age";
    /** 回访超期作废：计划日期超过 N 个月仍未登记，就不再提醒 */
    private static final String KEY_VISIT_VOID_MONTHS = "visit.void.months";

    /** 各类型提醒的收件岗位配置，值为逗号分隔的岗位名称 */
    private static final String KEY_POST_VACCINE = "reminder.post.vaccine";
    private static final String KEY_POST_DEWORM = "reminder.post.deworm";
    private static final String KEY_POST_VISIT = "reminder.post.visit";
    private static final String KEY_POST_STOCK = "reminder.post.stock";
    private static final String KEY_POST_REFERRAL = "reminder.post.referral";
    private static final String KEY_POST_SENIOR = "reminder.post.senior";

    /**
     * 读取文本配置项，缺失时返回默认值
     */
    private String cfgStr(String key, String def)
    {
        try
        {
            CatConfig query = new CatConfig();
            query.setConfigKey(key);
            List<CatConfig> list = catConfigMapper.selectCatConfigList(query);
            if (list != null && !list.isEmpty() && list.get(0).getConfigValue() != null)
            {
                return list.get(0).getConfigValue().trim();
            }
        }
        catch (Exception ignored)
        {
        }
        return def;
    }

    /**
     * 按岗位配置解析收件人登录名，多个用逗号拼接
     * 配置为空或岗位下没有启用用户时返回 null，表示全员可见
     */
    private String resolveTargetUser(String configKey)
    {
        List<String> users = resolvePostUsers(configKey);
        return users.isEmpty() ? null : String.join(",", users);
    }

    /** 岗位对应的启用用户；配置为空或岗位下没人时返回空列表 */
    private List<String> resolvePostUsers(String configKey)
    {
        String posts = cfgStr(configKey, "");
        if (posts.isEmpty())
        {
            return new ArrayList<>();
        }
        List<String> postNames = new ArrayList<>();
        for (String p : posts.split(","))
        {
            String name = p.trim();
            if (!name.isEmpty())
            {
                postNames.add(name);
            }
        }
        if (postNames.isEmpty())
        {
            return new ArrayList<>();
        }
        List<String> users = catReminderMapper.selectUserNamesByPostNames(postNames);
        return users == null ? new ArrayList<>() : users;
    }

    /**
     * 按猫分发的提醒收件人：该猫所在病房在「病房授权」里配置的人 + 对应岗位医生。
     * <p>
     * 病房没配授权人、或猫还没分配病房时，退回只发岗位医生；
     * 两边都取不到才返回 null（全员可见），避免提醒直接丢掉。
     */
    private String resolveCatTarget(Long catId, List<String> postUsers, Map<Long, List<String>> wardCache)
    {
        Set<String> names = new LinkedHashSet<>();
        if (catId != null)
        {
            CatProfile cat = catProfileMapper.selectCatProfileById(catId);
            Long wardId = cat == null ? null : cat.getWardId();
            if (wardId != null)
            {
                names.addAll(wardCache.computeIfAbsent(wardId, id -> {
                    List<String> users = catReminderMapper.selectWardAssistantNames(id);
                    return users == null ? new ArrayList<>() : users;
                }));
            }
        }
        if (postUsers != null)
        {
            names.addAll(postUsers);
        }
        if (names.isEmpty())
        {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String name : names)
        {
            if (name == null || name.isEmpty())
            {
                continue;
            }
            int extra = (sb.length() == 0 ? 0 : 1) + name.length();
            if (sb.length() + extra > MAX_TARGET_USER_LEN)
            {
                log.warn("提醒收件人超过 {} 字符，已截断", MAX_TARGET_USER_LEN);
                break;
            }
            if (sb.length() > 0)
            {
                sb.append(',');
            }
            sb.append(name);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /**
     * 读取整数配置项，缺失时返回默认值
     */
    private int cfgInt(String key, int def)
    {
        try
        {
            CatConfig query = new CatConfig();
            query.setConfigKey(key);
            List<CatConfig> list = catConfigMapper.selectCatConfigList(query);
            if (list != null && !list.isEmpty() && list.get(0).getConfigValue() != null)
            {
                return Integer.parseInt(list.get(0).getConfigValue().trim());
            }
        }
        catch (Exception ignored)
        {
        }
        return def;
    }

    /**
     * 生成所有到期提醒
     */
    public int generateAll()
    {
        int count = 0;
        count += generateVaccineReminders();
        count += generateDewormReminders();
        count += generateVisitReminders();
        count += generateStockReminders();
        count += generateReferralReminders();
        count += generateSeniorReminders();
        // 用药疗程兜底：昨天到期但没打卡的，也要生成「疗程结束待复诊」
        count += medicationCourseService.generateEndedCourses();
        return count;
    }

    /**
     * 判断同一业务对象是否已经生成过提醒，避免重复插入
     * 这里不看已读状态：已读是按人记录的，读了不代表业务已处理，
     * 只要提醒还在列表里就不应该每天再生成一条新的
     */
    private boolean exists(CatReminder reminder)
    {
        return catReminderMapper.selectCountByBizKey(reminder) > 0;
    }

    private boolean insertIfAbsent(CatReminder reminder)
    {
        if (!exists(reminder))
        {
            try
            {
                catReminderMapper.insertCatReminder(reminder);
                return true;
            }
            catch (Exception e)
            {
                // 单条提醒写失败（如字段超长）只跳过这条，不影响本轮其余提醒
                log.warn("写入提醒失败，已跳过：type={}, catId={}, err={}",
                        reminder.getReminderType(), reminder.getCatId(), e.getMessage());
            }
        }
        return false;
    }

    private String catName(Long catId)
    {
        if (catId == null)
        {
            return "";
        }
        CatProfile cat = catProfileMapper.selectCatProfileById(catId);
        return cat != null && cat.getCatName() != null ? cat.getCatName() : "";
    }

    /**
     * 疫苗到期提醒（到期前 N 天 ~ 过期 N 天内，N 由 cat_config 配置）
     */
    private int generateVaccineReminders()
    {
        int count = 0;
        int advance = cfgInt(KEY_ADVANCE, 7);
        int overdue = cfgInt(KEY_OVERDUE, 7);
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, advance);
        Date deadline = c.getTime();
        c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, -overdue);
        Date earliest = c.getTime();

        List<CatVaccine> vaccines = catVaccineMapper.selectCatVaccineList(new CatVaccine());
        // 疫苗提醒按猫所在病房分发：病房授权的人 + 岗位医生
        List<String> postUsers = resolvePostUsers(KEY_POST_VACCINE);
        Map<Long, List<String>> wardCache = new HashMap<>();
        for (CatVaccine v : vaccines)
        {
            if (v.getNextDate() == null || v.getNextDate().before(earliest) || v.getNextDate().after(deadline))
            {
                continue;
            }
            CatReminder reminder = new CatReminder();
            reminder.setCatId(v.getCatId());
            reminder.setSourceType("vaccine");
            reminder.setSourceId(v.getVaccineId());
            reminder.setReminderType("疫苗");
            reminder.setTitle("疫苗到期提醒");
            reminder.setContent("猫咪「" + catName(v.getCatId()) + "」疫苗到期：" + nvl(v.getVaccineType()));
            reminder.setRemindDate(v.getNextDate());
            reminder.setStatus("0");
            reminder.setTargetUser(resolveCatTarget(v.getCatId(), postUsers, wardCache));
            if (insertIfAbsent(reminder))
            {
                count++;
            }
        }
        return count;
    }

    /**
     * 驱虫到期提醒（到期前 N 天 ~ 过期 N 天内，N 由 cat_config 配置）
     */
    private int generateDewormReminders()
    {
        int count = 0;
        int advance = cfgInt(KEY_ADVANCE, 7);
        int overdue = cfgInt(KEY_OVERDUE, 7);
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, advance);
        Date deadline = c.getTime();
        c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, -overdue);
        Date earliest = c.getTime();

        List<CatDeworm> deworms = catDewormMapper.selectCatDewormList(new CatDeworm());
        // 驱虫提醒和疫苗一样，按猫所在病房分发
        List<String> postUsers = resolvePostUsers(KEY_POST_DEWORM);
        Map<Long, List<String>> wardCache = new HashMap<>();
        for (CatDeworm d : deworms)
        {
            if (d.getNextDate() == null || d.getNextDate().before(earliest) || d.getNextDate().after(deadline))
            {
                continue;
            }
            CatReminder reminder = new CatReminder();
            reminder.setCatId(d.getCatId());
            reminder.setSourceType("deworm");
            reminder.setSourceId(d.getDewormId());
            reminder.setReminderType("驱虫");
            reminder.setTitle("驱虫到期提醒");
            reminder.setContent("猫咪「" + catName(d.getCatId()) + "」驱虫到期：" + nvl(d.getDewormType()));
            reminder.setRemindDate(d.getNextDate());
            reminder.setStatus("0");
            reminder.setTargetUser(resolveCatTarget(d.getCatId(), postUsers, wardCache));
            if (insertIfAbsent(reminder))
            {
                count++;
            }
        }
        return count;
    }

    /**
     * 领养回访到期提醒
     * <p>
     * 生成之前先把「计划日期已经过去太久还没登记」的计划作废：
     * 回访只在领养后 3 天 / 1 个月 / 3 个月有意义，一年后还在报没有价值。
     * 作废条件里的月数走 cat_config（visit.void.months，默认 3）。
     */
    private int generateVisitReminders()
    {
        int count = 0;
        int voidMonths = cfgInt(KEY_VISIT_VOID_MONTHS, 3);
        Calendar limitCal = Calendar.getInstance();
        limitCal.add(Calendar.MONTH, -Math.max(voidMonths, 1));
        Date limit = limitCal.getTime();

        CatVisit query = new CatVisit();
        query.setVisitStatus("0"); // 待回访
        List<CatVisit> visits = catVisitMapper.selectCatVisitList(query);
        String target = resolveTargetUser(KEY_POST_VISIT);
        for (CatVisit v : visits)
        {
            if (v.getPlanDate() == null)
            {
                continue;
            }
            // 超期太久：置为已作废，连同已经生成的提醒一起收掉，不再打扰
            if (v.getPlanDate().before(limit))
            {
                catVisitMapper.updateVisitStatus(v.getVisitId(), "3");
                clearVisitReminders(v.getVisitId());
                continue;
            }
            CatReminder reminder = new CatReminder();
            reminder.setCatId(v.getCatId());
            reminder.setSourceType("visit");
            reminder.setSourceId(v.getVisitId());
            reminder.setReminderType("回访");
            reminder.setTitle("领养回访提醒");
            reminder.setContent("猫咪「" + catName(v.getCatId()) + "」领养回访计划「" + nvl(v.getPlanType()) + "」到期，请登记回访记录");
            reminder.setRemindDate(v.getPlanDate());
            reminder.setStatus("0");
            reminder.setTargetUser(target);
            if (insertIfAbsent(reminder))
            {
                count++;
            }
        }
        return count;
    }

    /**
     * 清除某条回访计划关联的提醒（含已读记录）
     */
    private void clearVisitReminders(Long visitId)
    {
        Long[] ids = new Long[] { visitId };
        List<Long> reminderIds = catReminderMapper.selectReminderIdsBySourceIds("visit", ids);
        if (reminderIds != null && !reminderIds.isEmpty())
        {
            catReminderMapper.deleteReminderReadByReminderIds(reminderIds.toArray(new Long[0]));
        }
        catReminderMapper.deleteRemindersBySourceIds("visit", ids);
    }

    /**
     * 库存不足提醒
     */
    private int generateStockReminders()
    {
        int count = 0;
        List<CatMaterial> materials = catMaterialMapper.selectCatMaterialList(new CatMaterial());
        String target = resolveTargetUser(KEY_POST_STOCK);
        for (CatMaterial m : materials)
        {
            if (m.getStock() != null && m.getMinStock() != null
                && m.getStock().compareTo(m.getMinStock()) <= 0)
            {
                CatReminder reminder = new CatReminder();
                reminder.setReminderType("库存");
                reminder.setTitle("库存不足提醒");
                // 内容里不放实时库存数，否则每次盘点数量变化都会生成一条新提醒
                reminder.setContent("物资「" + nvl(m.getMaterialName()) + "」库存低于预警值 " + m.getMinStock() + " "
                    + nvl(m.getUnit()) + "，请及时补货");
                reminder.setRemindDate(new Date());
                reminder.setStatus("0");
                reminder.setTargetUser(target);
                if (insertIfAbsent(reminder))
                {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * 外送医院待接回提醒（外送超过 N 天仍未出院/接回）
     */
    private int generateReferralReminders()
    {
        int count = 0;
        int pendingDays = cfgInt(KEY_REFERRAL, 7);
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, -pendingDays);
        Date deadline = c.getTime();

        CatReferral query = new CatReferral();
        query.setStatus("0"); // 外送中
        List<CatReferral> referrals = catReferralMapper.selectCatReferralList(query);
        String target = resolveTargetUser(KEY_POST_REFERRAL);
        for (CatReferral r : referrals)
        {
            if (r.getSendDate() == null || r.getSendDate().after(deadline))
            {
                continue;
            }
            CatReminder reminder = new CatReminder();
            reminder.setCatId(r.getCatId());
            reminder.setReminderType("转诊");
            reminder.setTitle("外送待接回提醒");
            reminder.setContent("猫咪「" + catName(r.getCatId()) + "」在「" + nvl(r.getHospitalName()) + "」治疗已超" + pendingDays
                + "天，请跟进接回或出院登记");
            reminder.setRemindDate(new Date());
            reminder.setStatus("0");
            reminder.setTargetUser(target);
            if (insertIfAbsent(reminder))
            {
                count++;
            }
        }
        return count;
    }

    /**
     * 老龄猫关注提醒（默认满 7 岁提醒一次）
     * <p>
     * 年龄不落库，靠出生日期实时算：猫一到岁数，下一次定时任务就会命中，
     * 不需要人工打「老龄」标记。同一只猫只会生成一条（sourceType + sourceId 去重）。
     */
    private int generateSeniorReminders()
    {
        int seniorAge = cfgInt(KEY_SENIOR_YEARS, 7);
        if (seniorAge <= 0)
        {
            return 0;
        }
        List<CatProfile> cats = catProfileMapper.selectSeniorCats(seniorAge);
        String target = resolveTargetUser(KEY_POST_SENIOR);
        int count = 0;
        for (CatProfile cat : cats)
        {
            String ageText = CatAgeUtils.formatAge(cat.getBirthDate(), "1".equals(cat.getBirthEstimated()));
            CatReminder reminder = new CatReminder();
            reminder.setCatId(cat.getCatId());
            reminder.setSourceType("senior");
            reminder.setSourceId(cat.getCatId());
            reminder.setReminderType("老龄");
            reminder.setTitle("老龄猫关注提醒");
            reminder.setContent("猫咪「" + nvl(cat.getCatName()) + "」已满 " + seniorAge + " 岁"
                + (ageText == null ? "" : "（当前 " + ageText + "）")
                + "，建议安排老年体检并调整照护方案");
            reminder.setRemindDate(new Date());
            reminder.setStatus("0");
            reminder.setTargetUser(target);
            if (insertIfAbsent(reminder))
            {
                count++;
            }
        }
        return count;
    }

    private String nvl(String s)
    {
        return s == null ? "" : s;
    }
}
