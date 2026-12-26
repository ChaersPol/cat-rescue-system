package com.ruoyi.cat.service.impl;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
import com.ruoyi.cat.domain.CatConfig;
import com.ruoyi.cat.domain.CatMedication;
import com.ruoyi.cat.domain.CatPrescription;
import com.ruoyi.cat.domain.CatPrescriptionItem;
import com.ruoyi.cat.domain.CatProfile;
import com.ruoyi.cat.domain.CatReminder;
import com.ruoyi.cat.mapper.CatConfigMapper;
import com.ruoyi.cat.mapper.CatMedicationMapper;
import com.ruoyi.cat.mapper.CatPrescriptionMapper;
import com.ruoyi.cat.mapper.CatProfileMapper;
import com.ruoyi.cat.mapper.CatReminderMapper;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.common.utils.StringUtils;

/**
 * 用药疗程提醒
 * <p>
 * 医生按疗程开药，最后一天吃完后用药记录就结束了，助理和医生都不会自动知道
 * 「该看效果、决定停药还是续药」。这里统一处理三类提醒：
 * <ul>
 *   <li>疗程结束待复诊：最后一天打卡时生成，另有每日定时任务兜底（没打卡也会提醒）</li>
 *   <li>新增用药：医生新开处方时推给该猫所在病房的授权助理 + 医生</li>
 *   <li>用药调整：改方后关闭旧的结疗待办，并重新通知助理按新方案执行</li>
 * </ul>
 * 粒度按「药品」：一张处方里各药疗程/间隔可能不同，不能等整张处方结束才提醒。
 *
 * @author ruoyi
 */
@Service
public class CatMedicationCourseService
{
    public static final String TYPE_MEDICATION = "用药";
    public static final String TITLE_COURSE_END = "疗程结束待复诊";
    public static final String TITLE_NEW = "新增用药提醒";
    public static final String TITLE_ADJUST = "用药处方调整";
    public static final String SOURCE_TYPE = "medication";

    /** 用药类提醒的收件岗位（医生），配置为空则只发病房助理 */
    private static final String KEY_POST_MEDICATION = "reminder.post.medication";
    private static final String DEFAULT_POST_MEDICATION = "主治医生,住院医师";
    /** target_user 列宽 512，留点余量按 500 截断，绝不让收件人超长写库失败 */
    private static final int MAX_TARGET_USER_LEN = 500;

    private static final Logger log = LoggerFactory.getLogger(CatMedicationCourseService.class);

    @Autowired
    private CatMedicationMapper medicationMapper;
    @Autowired
    private CatPrescriptionMapper prescriptionMapper;
    @Autowired
    private CatProfileMapper catProfileMapper;
    @Autowired
    private CatReminderMapper reminderMapper;
    @Autowired
    private CatConfigMapper catConfigMapper;

    /**
     * 打卡完成时调用：找出本组里今天已是最后一剂的药，生成待复诊提醒。
     *
     * @return 给前端弹窗用的文案（为空表示今天没有结束的疗程）
     */
    public List<String> onGroupCompleted(Long catId, Date useDate, String timePeriod)
    {
        List<String> tips = new ArrayList<>();
        List<CatMedication> details = medicationMapper.selectGroupDetails(catId, useDate, timePeriod);
        if (details == null || details.isEmpty())
        {
            return tips;
        }
        Set<String> handled = new LinkedHashSet<>();
        for (CatMedication detail : details)
        {
            if (detail.getPrescriptionId() == null || StringUtils.isEmpty(detail.getDrugName()))
            {
                continue;
            }
            String key = detail.getPrescriptionId() + "|" + detail.getDrugName();
            if (!handled.add(key))
            {
                continue;
            }
            // 还有后续用药记录说明疗程没结束
            if (medicationMapper.countFutureByDrug(catId, detail.getPrescriptionId(), detail.getDrugName(), useDate) > 0)
            {
                continue;
            }
            CatPrescription prescription = prescriptionMapper.selectCatPrescriptionById(detail.getPrescriptionId());
            if (prescription == null)
            {
                continue;
            }
            int days = effectiveDays(prescription, detail.getDrugName());
            tips.add("《" + detail.getDrugName() + "》今天是疗程最后一天（共 " + days + " 天）");
            createCourseEndReminder(catId, prescription, detail.getDrugName(), days, useDate);
        }
        return tips;
    }

    /**
     * 处方保存后调用：新开方推「新增用药」；改方关闭旧的结疗待办并推「用药调整」。
     * 只改医嘱/备注等不影响执行的内容时不重复打扰。
     */
    public void onPrescriptionSaved(CatPrescription prescription, boolean isNew, boolean planChanged)
    {
        if (prescription == null || prescription.getPrescriptionId() == null)
        {
            return;
        }
        try
        {
            if (!isNew)
            {
                // 方案变了，之前按旧疗程生成的结疗待办全部失效，先关掉避免误报
                reminderMapper.closePendingCourseReminders(prescription.getPrescriptionId(),
                        "处方已调整，自动关闭", currentOperator());
                if (!planChanged)
                {
                    return;
                }
            }
            CatProfile cat = catProfileMapper.selectCatProfileById(prescription.getCatId());
            String catName = cat == null ? "该猫" : cat.getCatName();
            String plan = drugPlanText(prescription);
            String content = isNew
                    ? "猫咪「" + catName + "」新增用药：" + plan + "，请按用药记录按时打卡。"
                    : "猫咪「" + catName + "」的用药处方已调整：" + plan + "，请按新的用药记录打卡。";
            createIfAbsent(prescription.getCatId(), prescription, isNew ? TITLE_NEW : TITLE_ADJUST,
                    content, new Date(), cat);
        }
        catch (Exception e)
        {
            // 提醒是附带动作，写失败不能把保存处方/诊断的主事务一起拖回滚
            log.warn("生成用药处方提醒失败（不影响处方保存）：{}", e.getMessage());
        }
    }

    /** 处方停用：把还没处理的结疗待办关掉 */
    public void onPrescriptionStopped(Long prescriptionId)
    {
        if (prescriptionId != null)
        {
            reminderMapper.closePendingCourseReminders(prescriptionId, "处方已停用，自动关闭",
                    currentOperator());
        }
    }

    /**
     * 每日兜底：昨天是疗程最后一天、但助理没打卡（或没触发）的，也生成待复诊提醒。
     */
    public int generateEndedCourses()
    {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        List<CatPrescription> list = prescriptionMapper.selectActiveForCourseReminder(toDate(yesterday));
        if (list == null || list.isEmpty())
        {
            return 0;
        }
        int count = 0;
        for (CatPrescription prescription : list)
        {
            List<CatPrescriptionItem> items = prescriptionMapper.selectItemsByPrescriptionId(prescription.getPrescriptionId());
            if (items == null || items.isEmpty())
            {
                continue;
            }
            for (CatPrescriptionItem item : items)
            {
                LocalDate start = item.getStartDate() != null
                        ? toLocalDate(item.getStartDate()) : toLocalDate(prescription.getStartDate());
                int days = item.getDays() != null && item.getDays() > 0 ? item.getDays() : safeDays(prescription);
                int interval = item.getIntervalDays() == null || item.getIntervalDays() < 1 ? 1 : item.getIntervalDays();
                // 最后一个用药日：按间隔对齐（每 3 天一次就是第 1、4、7… 天）
                int lastIndex = ((days - 1) / interval) * interval;
                LocalDate lastDay = start.plusDays(lastIndex);
                if (!lastDay.equals(yesterday))
                {
                    continue;
                }
                if (createCourseEndReminder(prescription.getCatId(), prescription, item.getDrugName(), days, toDate(yesterday)))
                {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * 打卡列表用：把一组的药补上「剂量 + 疗程天数 + 第几天」。
     * <p>
     * 每味药的结果写回明细（courseDays / courseText），同时拼成多行文案（一行一味药）：
     * drugPlans 如「氟康唑 5mg/kg（共7天）· 第2天\n甲硝唑 10mg/kg（共5天）· 第2天」；
     * 各药按自己的处方起始日算进度，所以不同天开的药互不影响。
     */
    public CourseSummary summarize(List<CatMedication> details)
    {
        return summarize(details, new HashMap<>(), new HashMap<>());
    }

    /**
     * 一次请求里多组共用同一份处方缓存：同一只猫的连续几天往往挂在同一张处方上，
     * 逐组各查一次库纯属浪费，翻页时这点开销占比不小。
     *
     * @param rxCache    处方缓存（prescriptionId → 处方），整次请求共用一个
     * @param chainCache 处方链缓存（catId|药名|间隔 → 链），整次请求共用一个
     */
    public CourseSummary summarize(List<CatMedication> details, Map<Long, CatPrescription> rxCache,
                                   Map<String, List<Map<String, Object>>> chainCache)
    {
        CourseSummary summary = new CourseSummary();
        if (details == null || details.isEmpty())
        {
            return summary;
        }
        List<String> plans = new ArrayList<>();
        Set<String> progresses = new LinkedHashSet<>();
        for (CatMedication detail : details)
        {
            String drug = detail.getDrugName() == null ? "" : detail.getDrugName().trim();
            if (drug.isEmpty())
            {
                continue;
            }
            StringBuilder plan = new StringBuilder(drug);
            if (StringUtils.isNotEmpty(detail.getDosage()))
            {
                plan.append(' ').append(detail.getDosage().trim());
            }
            // 最后一天 / 倒数前一天单独标出来，前端用红字提醒该复诊或续药
            boolean endingSoon = false;
            if (detail.getPrescriptionId() != null)
            {
                CatPrescription rx = rxCache.computeIfAbsent(detail.getPrescriptionId(),
                        prescriptionMapper::selectCatPrescriptionById);
                if (rx != null)
                {
                    Integer days = itemDays(rx, drug);
                    int interval = itemInterval(rx, drug);
                    if (days != null && days > 0)
                    {
                        // 长期吃的药会续方：把同药、同间隔、日期首尾相接的处方串成一条链，
                        // 天数累加，第31天显示「第31天/共60天」；换药/断药/改间隔自然断开
                        // key 必须带 catId：缓存会在一次请求里跨多只猫共享
                        List<Map<String, Object>> chain = chainCache.computeIfAbsent(drug + "|" + interval + "|" + rx.getCatId(),
                                k -> loadDrugChain(rx.getCatId(), drug));
                        // 每味药可单独设开始日期（复诊沿用的药保留原开始日期），进度从自己的开始日算
                        Date drugStart = itemStartDate(rx, drug);
                        CourseSpan span = buildSpan(chain, rx.getPrescriptionId(), drugStart, days, interval);
                        int totalDays = span.totalDays > 0 ? span.totalDays : days;
                        plan.append("（共").append(totalDays).append("天）");
                        CourseProgress progress = courseProgress(span, totalDays, interval, detail.getUseDate());
                        if (progress != null)
                        {
                            detail.setCourseDays(totalDays);
                            detail.setCourseText(progress.text);
                            progresses.add(progress.text);
                            // 每味药各算各的疗程和进度：同一张处方里各药起始日/天数可能不同，
                            // 拼在药名后面如「泼尼松龙片（共7天）· 第2天」，前端一行一味药
                            plan.append(" · ").append(progress.text.split("/")[0]);
                            endingSoon = progress.endingSoon;
                        }
                    }
                }
            }
            Map<String, Object> planLine = new java.util.LinkedHashMap<>();
            planLine.put("text", plan.toString());
            planLine.put("urgent", endingSoon);
            summary.getPlanLines().add(planLine);
            plans.add(plan.toString());
        }
        summary.setPlansText(String.join("\n", plans));
        summary.setCourseText(progresses.size() == 1 ? progresses.iterator().next() : null);
        return summary;
    }

    /** 一处连续用药：段起点 + 累计天数/次数 + 进入当前处方前已用掉的次数 */
    private static class CourseSpan
    {
        Date startDate;
        int totalDays;
        int totalDoses;
        int dosesBefore;
    }

    /** 「第X天/共N天」及其是否已到最后一两天 */
    private static class CourseProgress
    {
        String text;
        boolean endingSoon;
    }

    /** 取这只猫这个药的处方链；查询失败只影响展示，退化成单张处方，不阻断打卡 */
    private List<Map<String, Object>> loadDrugChain(Long catId, String drug)
    {
        if (catId == null)
        {
            return new ArrayList<>();
        }
        try
        {
            List<Map<String, Object>> chain = prescriptionMapper.selectDrugCourseList(catId, drug);
            return chain == null ? new ArrayList<>() : chain;
        }
        catch (Exception e)
        {
            return new ArrayList<>();
        }
    }

    /**
     * 找出当前处方所在的连续用药段：
     * 上一张处方的最后用药日 + 1 天就是下一张处方的开始日，才算「接着吃」，且间隔必须一致。
     * 断药、换药、改间隔都会另起一段，新段从第 1 天开始。
     */
    private CourseSpan buildSpan(List<Map<String, Object>> chain, Long currentId, Date currentStart,
                                 int currentDays, int interval)
    {
        CourseSpan span = new CourseSpan();
        span.startDate = currentStart;
        span.totalDays = currentDays;
        span.totalDoses = doses(currentDays, interval);
        span.dosesBefore = 0;
        if (chain == null || chain.isEmpty())
        {
            return span;
        }
        List<ChainRow> rows = new ArrayList<>();
        for (Map<String, Object> item : chain)
        {
            ChainRow row = ChainRow.of(item);
            if (row != null)
            {
                rows.add(row);
            }
        }
        int index = -1;
        for (int i = 0; i < rows.size(); i++)
        {
            if (currentId != null && currentId.equals(rows.get(i).prescriptionId))
            {
                index = i;
                break;
            }
        }
        if (index < 0)
        {
            return span;
        }
        int left = index;
        while (left > 0)
        {
            ChainRow prev = rows.get(left - 1);
            ChainRow cur = rows.get(left);
            if (prev.intervalDays != interval || !prev.end().plusDays(1).equals(cur.start))
            {
                break;
            }
            left--;
        }
        int right = index;
        while (right < rows.size() - 1)
        {
            ChainRow next = rows.get(right + 1);
            ChainRow cur = rows.get(right);
            if (next.intervalDays != interval || !cur.end().plusDays(1).equals(next.start))
            {
                break;
            }
            right++;
        }
        int totalDays = 0;
        int totalDoses = 0;
        int dosesBefore = 0;
        for (int i = left; i <= right; i++)
        {
            ChainRow row = rows.get(i);
            int rowDoses = doses(row.days, interval);
            totalDays += row.days;
            totalDoses += rowDoses;
            if (i < index)
            {
                dosesBefore += rowDoses;
            }
        }
        span.startDate = toDate(rows.get(left).start);
        span.totalDays = totalDays;
        span.totalDoses = totalDoses;
        span.dosesBefore = dosesBefore;
        return span;
    }

    /** 第几天/第几次：每天用药按天累计，间隔用药按实际给药次数累计 */
    private CourseProgress courseProgress(CourseSpan span, int totalDays, int interval, Date useDate)
    {
        if (span.startDate == null || useDate == null)
        {
            return null;
        }
        int dayIndex = (int) ChronoUnit.DAYS.between(toLocalDate(span.startDate), toLocalDate(useDate)) + 1;
        if (dayIndex < 1)
        {
            return null;
        }
        int totalUnits = interval <= 1 ? totalDays : Math.max(span.totalDoses, 1);
        int currentUnit = interval <= 1 ? dayIndex : span.dosesBefore + (dayIndex - 1) / interval + 1;
        if (currentUnit > totalUnits)
        {
            return null;
        }
        CourseProgress progress = new CourseProgress();
        progress.text = interval <= 1
                ? "第" + currentUnit + "天/共" + totalUnits + "天"
                : "第" + currentUnit + "次/共" + totalUnits + "次";
        progress.endingSoon = totalUnits - currentUnit <= 1;
        return progress;
    }

    private int doses(int days, int interval)
    {
        return (days - 1) / interval + 1;
    }

    /** 处方链里的一行：处方、起始日、该药天数、间隔 */
    private static class ChainRow
    {
        Long prescriptionId;
        LocalDate start;
        int days;
        int intervalDays;

        static ChainRow of(Map<String, Object> map)
        {
            Object id = map.get("prescriptionId");
            Object start = map.get("startDate");
            Object days = map.get("days");
            Object interval = map.get("intervalDays");
            if (id == null || !(start instanceof Date) || !(days instanceof Number))
            {
                return null;
            }
            ChainRow row = new ChainRow();
            row.prescriptionId = ((Number) id).longValue();
            row.start = toLocalDateStatic((Date) start);
            row.days = ((Number) days).intValue();
            row.intervalDays = interval instanceof Number && ((Number) interval).intValue() > 0
                    ? ((Number) interval).intValue() : 1;
            return row.start == null || row.days <= 0 ? null : row;
        }

        LocalDate end()
        {
            return start.plusDays((long) (days - 1) / intervalDays * intervalDays);
        }
    }

    /** java.sql.Date 直接调 toInstant() 会抛异常，必须先判子类 */
    private static LocalDate toLocalDateStatic(Date date)
    {
        if (date instanceof java.sql.Date)
        {
            return ((java.sql.Date) date).toLocalDate();
        }
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private Integer itemDays(CatPrescription rx, String drug)
    {
        CatPrescriptionItem item = findItem(rx, drug);
        if (item != null && item.getDays() != null && item.getDays() > 0)
        {
            return item.getDays();
        }
        return safeDays(rx);
    }

    private Date itemStartDate(CatPrescription rx, String drug)
    {
        CatPrescriptionItem item = findItem(rx, drug);
        if (item != null && item.getStartDate() != null)
        {
            return item.getStartDate();
        }
        return rx.getStartDate();
    }

    private int itemInterval(CatPrescription rx, String drug)
    {
        CatPrescriptionItem item = findItem(rx, drug);
        return item == null || item.getIntervalDays() == null || item.getIntervalDays() < 1 ? 1 : item.getIntervalDays();
    }

    private CatPrescriptionItem findItem(CatPrescription rx, String drug)
    {
        List<CatPrescriptionItem> items = rx.getItems();
        if (items == null || items.isEmpty())
        {
            items = prescriptionMapper.selectItemsByPrescriptionId(rx.getPrescriptionId());
            // 同一处方会按药调用多次，取一次挂到对象上，避免重复查库
            rx.setItems(items);
        }
        if (items != null)
        {
            for (CatPrescriptionItem item : items)
            {
                if (drug.equals(item.getDrugName()))
                {
                    return item;
                }
            }
        }
        return null;
    }

    /** 一组用药的展示摘要（非表字段） */
    public static class CourseSummary
    {
        private String plansText;
        private String courseText;
        /** 按药拆开的行：{text, urgent}，urgent=true 表示最后一天或倒数前一天 */
        private List<Map<String, Object>> planLines = new ArrayList<>();

        public List<Map<String, Object>> getPlanLines()
        {
            return planLines;
        }

        public String getPlansText()
        {
            return plansText;
        }

        public void setPlansText(String plansText)
        {
            this.plansText = plansText;
        }

        public String getCourseText()
        {
            return courseText;
        }

        public void setCourseText(String courseText)
        {
            this.courseText = courseText;
        }
    }

    private boolean createCourseEndReminder(Long catId, CatPrescription prescription, String drugName,
                                            int days, Date endDate)
    {
        CatProfile cat = catProfileMapper.selectCatProfileById(catId);
        String catName = cat == null ? "该猫" : cat.getCatName();
        String content = "猫咪「" + catName + "」的《" + drugName + "》今天是疗程最后一天（共 " + days
                + " 天），请留意用药后的情况；是否需要继续用药或停药，请联系医生复查确认。";
        return createIfAbsent(catId, prescription, TITLE_COURSE_END, content, endDate, cat);
    }

    /** 同一猫 + 类型 + 内容只生成一条，重复保存/重复扫描不会刷屏 */
    private boolean createIfAbsent(Long catId, CatPrescription prescription, String title, String content,
                                   Date remindDate, CatProfile cat)
    {
        try
        {
            CatReminder probe = new CatReminder();
            probe.setReminderType(TYPE_MEDICATION);
            probe.setCatId(catId);
            probe.setContent(content);
            if (reminderMapper.selectCountByBizKey(probe) > 0)
            {
                return false;
            }
            CatReminder reminder = new CatReminder();
            reminder.setCatId(catId);
            reminder.setSourceType(SOURCE_TYPE);
            reminder.setSourceId(prescription.getPrescriptionId());
            reminder.setReminderType(TYPE_MEDICATION);
            reminder.setTitle(title);
            reminder.setContent(content);
            reminder.setRemindDate(remindDate);
            reminder.setHandleStatus("0");
            reminder.setTargetUser(resolveTargetUser(cat));
            // 定时任务里没有登录上下文，取不到用户名时记为 system
            reminder.setCreateBy(currentOperator());
            reminderMapper.insertCatReminder(reminder);
            return true;
        }
        catch (Exception e)
        {
            // 提醒是打卡/保存处方的附带动作，写失败不能把主事务拖回滚（曾因此打卡存不上）
            log.warn("写入用药提醒失败（不影响主业务）：catId={}, title={}, err={}", catId, title, e.getMessage());
            return false;
        }
    }

    /**
     * 收件人：猫所在病房的授权助理 + 医生岗位。
     * 两边都取不到时返回 null（全员可见），避免提醒直接丢掉。
     */
    private String resolveTargetUser(CatProfile cat)
    {
        Set<String> names = new LinkedHashSet<>();
        if (cat != null && cat.getWardId() != null)
        {
            List<String> assistants = reminderMapper.selectWardAssistantNames(cat.getWardId());
            if (assistants != null)
            {
                names.addAll(assistants);
            }
        }
        String posts = cfgStr(KEY_POST_MEDICATION, DEFAULT_POST_MEDICATION);
        if (StringUtils.isNotEmpty(posts))
        {
            List<String> postNames = new ArrayList<>();
            for (String p : posts.split(","))
            {
                if (StringUtils.isNotEmpty(p.trim()))
                {
                    postNames.add(p.trim());
                }
            }
            if (!postNames.isEmpty())
            {
                List<String> doctors = reminderMapper.selectUserNamesByPostNames(postNames);
                if (doctors != null)
                {
                    names.addAll(doctors);
                }
            }
        }
        return joinTargetUser(names);
    }

    /**
     * 收件人拼成逗号分隔串，超过列宽就按人截断（后面的收件人丢掉），
     * 宁可少通知一个人，也不能让整条提醒写不进去把主业务拖挂。
     */
    private String joinTargetUser(Set<String> names)
    {
        if (names == null || names.isEmpty())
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
                log.warn("提醒收件人超过 {} 字符，已截断：原有 {} 人", MAX_TARGET_USER_LEN, names.size());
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

    private int effectiveDays(CatPrescription prescription, String drugName)
    {
        List<CatPrescriptionItem> items = prescriptionMapper.selectItemsByPrescriptionId(prescription.getPrescriptionId());
        if (items != null)
        {
            for (CatPrescriptionItem item : items)
            {
                if (item.getDrugName() != null && item.getDrugName().equals(drugName)
                        && item.getDays() != null && item.getDays() > 0)
                {
                    return item.getDays();
                }
            }
        }
        return safeDays(prescription);
    }

    private int safeDays(CatPrescription prescription)
    {
        return prescription.getDays() == null || prescription.getDays() < 1 ? 1 : prescription.getDays();
    }

    /**
     * 处方用药方案文案：疗程天数以明细行为准（主表 days 只是表单默认值），
     * 各药天数一致时写「速诺、甲硝唑 共 7 天」，不一致时逐药列出「速诺 7 天、甲硝唑 5 天」。
     */
    private String drugPlanText(CatPrescription prescription)
    {
        List<CatPrescriptionItem> items = prescription.getItems();
        if (items == null || items.isEmpty())
        {
            items = prescriptionMapper.selectItemsByPrescriptionId(prescription.getPrescriptionId());
        }
        List<String> names = new ArrayList<>();
        List<String> perDrug = new ArrayList<>();
        Integer commonDays = null;
        boolean sameDays = true;
        if (items != null)
        {
            for (CatPrescriptionItem item : items)
            {
                if (StringUtils.isEmpty(item.getDrugName()))
                {
                    continue;
                }
                String name = item.getDrugName().trim();
                int days = item.getDays() != null && item.getDays() > 0 ? item.getDays() : safeDays(prescription);
                names.add(name);
                perDrug.add(name + " " + days + " 天");
                if (commonDays == null)
                {
                    commonDays = days;
                }
                else if (commonDays != days)
                {
                    sameDays = false;
                }
            }
        }
        if (names.isEmpty())
        {
            return "（未填药品）";
        }
        if (!sameDays)
        {
            return String.join("、", perDrug);
        }
        return names.size() == 1
                ? names.get(0) + " " + commonDays + " 天"
                : String.join("、", names) + " 各 " + commonDays + " 天";
    }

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

    private LocalDate toLocalDate(Date date)
    {
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    /** 定时任务没有登录上下文，取不到用户名时兜底为 system */
    private String currentOperator()
    {
        try
        {
            return SecurityUtils.getUsername();
        }
        catch (Exception e)
        {
            return "system";
        }
    }

    private Date toDate(LocalDate localDate)
    {
        return Date.from(localDate.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }
}
