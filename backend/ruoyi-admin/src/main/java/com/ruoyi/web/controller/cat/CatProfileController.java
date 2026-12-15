package com.ruoyi.web.controller.cat;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.text.SimpleDateFormat;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.core.page.TableDataInfo;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.StringUtils;
import com.ruoyi.common.utils.poi.ExcelUtil;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.cat.domain.CatProfile;
import com.ruoyi.cat.domain.CatBase;
import com.ruoyi.cat.domain.CatPhoto;
import com.ruoyi.cat.domain.CatFlow;
import com.ruoyi.cat.domain.CatDiagnosis;
import com.ruoyi.cat.domain.CatMedication;
import com.ruoyi.cat.domain.CatVaccine;
import com.ruoyi.cat.domain.CatDeworm;
import com.ruoyi.cat.domain.CatReferral;
import com.ruoyi.cat.domain.CatDeath;
import com.ruoyi.cat.domain.CatTnr;
import com.ruoyi.cat.domain.CatRelease;
import com.ruoyi.cat.domain.CatAdoption;
import com.ruoyi.cat.mapper.CatProfileMapper;
import com.ruoyi.cat.mapper.CatBaseMapper;
import com.ruoyi.cat.mapper.CatPhotoMapper;
import com.ruoyi.cat.mapper.CatFlowMapper;
import com.ruoyi.cat.mapper.CatDiagnosisMapper;
import com.ruoyi.cat.mapper.CatMedicationMapper;
import com.ruoyi.cat.mapper.CatVaccineMapper;
import com.ruoyi.cat.mapper.CatDewormMapper;
import com.ruoyi.cat.mapper.CatReferralMapper;
import com.ruoyi.cat.mapper.CatDeathMapper;
import com.ruoyi.cat.mapper.CatTnrMapper;
import com.ruoyi.cat.mapper.CatReleaseMapper;
import com.ruoyi.cat.mapper.CatAdoptionMapper;
import com.ruoyi.cat.service.ICatProfileService;
import com.ruoyi.cat.service.ICatWardAuthService;
import com.ruoyi.cat.util.CatImmunizationRule;

/**
 * 猫咪档案 控制器
 * 
 * @author ruoyi
 */
@RestController
@RequestMapping("/cat/profile")
public class CatProfileController extends BaseController
{
    @Autowired
    private ICatProfileService catIdService;

    @Autowired
    private com.ruoyi.cat.service.CatArchivePdfService catArchivePdfService;

    @Autowired
    private ICatWardAuthService catWardAuthService;

    @Autowired
    private CatProfileMapper catProfileMapper;
    @Autowired
    private CatBaseMapper catBaseMapper;
    @Autowired
    private CatPhotoMapper catPhotoMapper;
    @Autowired
    private CatFlowMapper catFlowMapper;
    @Autowired
    private CatDiagnosisMapper catDiagnosisMapper;
    @Autowired
    private CatMedicationMapper catMedicationMapper;
    @Autowired
    private CatVaccineMapper vaccineMapper;
    @Autowired
    private CatDewormMapper dewormMapper;
    @Autowired
    private CatReferralMapper referralMapper;
    @Autowired
    private CatDeathMapper catDeathMapper;
    @Autowired
    private CatTnrMapper catTnrMapper;
    @Autowired
    private CatReleaseMapper catReleaseMapper;
    @Autowired
    private CatAdoptionMapper catAdoptionMapper;

    @Autowired
    private com.ruoyi.cat.service.impl.CatImmunizationSummaryService immunizationSummaryService;

    /**
     * 建档查重：名字或别名已经有档案时返回，前端二次确认，避免同一只猫被重复建档
     * （救助站常有同名猫，所以只提醒不禁止）
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:list')")
    @GetMapping("/duplicates")
    public AjaxResult duplicates(String catName, String alias, Long excludeCatId)
    {
        if (StringUtils.isEmpty(catName) && StringUtils.isEmpty(alias))
        {
            return success(new ArrayList<>());
        }
        return success(catProfileMapper.selectNameDuplicates(catName, alias, excludeCatId));
    }

    /**
     * 单猫完整档案（档案详情页用）
     * <p>
     * 一次性返回基础信息、标签、相册、流转轨迹，以及按时间倒序合并的
     * 诊断 / 用药 / 疫苗 / 驱虫 / 转诊 / 流转 / 死亡 / 领养 / TNR / 放归 时间线，
     * 对应需求文档 6.6「病历时间线展示」与 4.2「档案内可查看完整流转轨迹」。
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:query')")
    @GetMapping("/archive/{catId}")
    public AjaxResult archive(@PathVariable("catId") Long catId)
    {
        CatProfile profile = catIdService.selectCatProfileById(catId);
        if (profile == null)
        {
            return AjaxResult.error("猫咪档案不存在");
        }

        Map<String, Object> result = new HashMap<>();
        result.put("profile", profile);
        result.put("tagNames", catProfileMapper.selectTagNamesByCatId(catId));
        result.put("tagIds", catProfileMapper.selectTagIdsByCatId(catId));

        // 相册只返回猫咪真实照片（按拍摄时间倒序），信息卡不混进相册，避免找猫时封面全是纸卡
        CatPhoto photoQuery = new CatPhoto();
        photoQuery.setCatId(catId);
        List<CatPhoto> photos = catPhotoMapper.selectCatPhotoList(photoQuery);
        result.put("photos", photos);
        result.put("avatar", pickCoverUrl(photos));

        // 信息卡留档单独返回，只在详情页右侧「信息卡留档」区和相册页「信息卡」视图展示
        CatPhoto cardQuery = new CatPhoto();
        cardQuery.setCatId(catId);
        cardQuery.setFolder("信息卡");
        result.put("cardPhotos", catPhotoMapper.selectCatPhotoList(cardQuery));

        // 流转轨迹（按时间正序，界面与「按阶段看病历」都依赖这个顺序）
        CatFlow flowQuery = new CatFlow();
        flowQuery.setCatId(catId);
        List<CatFlow> flows = catFlowMapper.selectCatFlowList(flowQuery);
        flows.sort((a, b) -> compareTime(a.getOperateTime(), b.getOperateTime()));
        result.put("flows", flows);
        result.put("baseNames", baseNameMap());

        // 领养、死亡、TNR、放归
        CatAdoption adoptionQuery = new CatAdoption();
        adoptionQuery.setCatId(catId);
        List<CatAdoption> adoptions = catAdoptionMapper.selectCatAdoptionList(adoptionQuery);
        result.put("adoption", adoptions.isEmpty() ? null : adoptions.get(0));

        CatDeath deathQuery = new CatDeath();
        deathQuery.setCatId(catId);
        List<CatDeath> deaths = catDeathMapper.selectCatDeathList(deathQuery);
        result.put("death", deaths.isEmpty() ? null : deaths.get(0));

        CatTnr tnrQuery = new CatTnr();
        tnrQuery.setCatId(catId);
        List<CatTnr> tnrs = catTnrMapper.selectCatTnrList(tnrQuery);
        result.put("tnr", tnrs.isEmpty() ? null : tnrs.get(0));

        CatRelease releaseQuery = new CatRelease();
        releaseQuery.setCatId(catId);
        List<CatRelease> releases = catReleaseMapper.selectCatReleaseList(releaseQuery);
        result.put("release", releases.isEmpty() ? null : releases.get(0));

        // 合并时间线（带上每条记录当时所在基地，便于按流转阶段划分）
        result.put("timeline", buildTimeline(catId, profile, flows));
        // 疫苗第几针 / 驱虫第几次的时间点汇总，用于档案页「免疫与驱虫」卡片
        result.put("vaccineSummary", buildVaccineSummary(catId));
        result.put("dewormSummary", buildDewormSummary(catId));
        // 免疫概览：基础免疫进度、狂犬/加强针到期日、上次体内外驱虫，不点进列表也能量出该不该补针
        result.put("immuneOverview", immunizationSummaryService.overview(catId, null));
        return success(result);
    }

    /**
     * 构建病历时间线：所有诊疗与流转记录按时间倒序合并
     * <p>
     * 每条记录都带 {@code baseId / baseName}，表示这条病历产生时猫咪所在的基地；
     * 前端可按某次流转节点把时间线截断，看「这次流转之前，病例是在哪个基地产生的」。
     */
    private List<Map<String, Object>> buildTimeline(Long catId, CatProfile profile, List<CatFlow> flowsAsc)
    {
        List<Map<String, Object>> timeline = new ArrayList<>();
        Map<Long, String> baseNames = baseNameMap();
        Long currentBaseId = profile == null ? null : profile.getBaseId();

        CatDiagnosis diagnosisQuery = new CatDiagnosis();
        diagnosisQuery.setCatId(catId);
        for (CatDiagnosis d : catDiagnosisMapper.selectCatDiagnosisList(diagnosisQuery))
        {
            Map<String, Object> item = newItem("诊断", d.getVisitDate(), d.getDoctor());
            item.put("title", d.getDiagnosisResult());
            item.put("content", d.getSymptoms());
            item.put("detail", d.getMedicalAdvice());
            item.put("checkItems", d.getCheckItems());
            item.put("photos", d.getCheckPhotos());
            item.put("correctionNote", d.getCorrectionNote());
            item.put("correctionBy", d.getCorrectionBy());
            item.put("correctionTime", d.getCorrectionTime());
            item.put("recordId", d.getDiagnosisId());
            // 诊断单自己记了治疗基地，直接用；没有就按当时的流转阶段推断
            putPlace(item, d.getBaseId() != null ? d.getBaseId()
                    : baseAt(d.getVisitDate(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        CatMedication medQuery = new CatMedication();
        medQuery.setCatId(catId);
        for (CatMedication m : catMedicationMapper.selectCatMedicationList(medQuery))
        {
            Map<String, Object> item = newItem("用药", m.getUseDate(), m.getExecutor());
            item.put("title", m.getDrugName() + (StringUtils.isEmpty(m.getDosage()) ? "" : " " + m.getDosage()));
            item.put("content", (m.getTimePeriod() == null ? "" : m.getTimePeriod()) + " " + (m.getAdministration() == null ? "" : m.getAdministration()));
            item.put("adverseReaction", m.getAdverseReaction());
            item.put("photos", m.getPhotos());
            item.put("recordId", m.getMedicationId());
            putPlace(item, baseAt(m.getUseDate(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        // 疫苗：只给基础免疫（第一/二/三针）编针次；狂犬、加强针是年度苗，不参与「第 N 针」
        CatVaccine vaccineQuery = new CatVaccine();
        vaccineQuery.setCatId(catId);
        List<CatVaccine> vaccines = vaccineMapper.selectCatVaccineList(vaccineQuery);
        vaccines.sort((a, b) -> compareTime(a.getVaccineDate(), b.getVaccineDate()));
        int doseNo = 0;
        for (CatVaccine v : vaccines)
        {
            String type = StringUtils.isEmpty(v.getVaccineType()) ? "疫苗" : v.getVaccineType();
            Map<String, Object> item = newItem("疫苗", v.getVaccineDate(), v.getResponsible());
            boolean baseDose = CatImmunizationRule.isBaseDose(type);
            if (baseDose)
            {
                doseNo++;
            }
            // 类型本身就写了「第一针」的不再重复拼；「狂犬/加强针」原样展示
            boolean needNo = baseDose && !type.contains("针");
            item.put("title", needNo ? type + "（第" + doseNo + "针）" : type);
            item.put("detail", v.getNextDate() == null ? null : "下次接种：" + new SimpleDateFormat("yyyy-MM-dd").format(v.getNextDate()));
            item.put("recordId", v.getVaccineId());
            item.put("doseNo", baseDose ? doseNo : null);
            putPlace(item, baseAt(v.getVaccineDate(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        // 驱虫：体内、体外分开编号，各自「第 N 次」，混着编号会让人以为体外也打了好几次
        CatDeworm dewormQuery = new CatDeworm();
        dewormQuery.setCatId(catId);
        List<CatDeworm> deworms = dewormMapper.selectCatDewormList(dewormQuery);
        deworms.sort((a, b) -> compareTime(a.getDewormDate(), b.getDewormDate()));
        int inNo = 0;
        int outNo = 0;
        for (CatDeworm dw : deworms)
        {
            boolean isOut = dw.getDewormType() != null && dw.getDewormType().contains("体外");
            int no = isOut ? ++outNo : ++inNo;
            Map<String, Object> item = newItem("驱虫", dw.getDewormDate(), null);
            String drug = StringUtils.isEmpty(dw.getDewormDrug()) ? "驱虫" : dw.getDewormDrug();
            item.put("title", drug + "（" + (isOut ? "体外" : "体内") + "第" + no + "次）");
            item.put("detail", dw.getNextDate() == null ? null : "下次驱虫：" + new SimpleDateFormat("yyyy-MM-dd").format(dw.getNextDate()));
            item.put("recordId", dw.getDewormId());
            item.put("doseNo", no);
            putPlace(item, baseAt(dw.getDewormDate(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        CatReferral referralQuery = new CatReferral();
        referralQuery.setCatId(catId);
        for (CatReferral r : referralMapper.selectCatReferralList(referralQuery))
        {
            Map<String, Object> item = newItem("转诊", r.getSendDate(), r.getCreateBy());
            item.put("title", r.getHospitalName());
            item.put("content", r.getSendReason());
            item.put("detail", r.getHospitalDiagnosis());
            item.put("hospitalResult", r.getResult());
            item.put("photos", r.getFiles());
            item.put("recordId", r.getReferralId());
            putPlace(item, baseAt(r.getSendDate(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        CatFlow flowQuery = new CatFlow();
        flowQuery.setCatId(catId);
        for (CatFlow f : catFlowMapper.selectCatFlowList(flowQuery))
        {
            Map<String, Object> item = newItem("流转", f.getOperateTime(), f.getOperateBy());
            item.put("title", f.getFlowType());
            item.put("content", f.getFlowReason());
            item.put("detail", f.getHospitalName());
            item.put("recordId", f.getFlowId());
            // 流转这条记录本身：写清从哪到哪，转入基地即流转之后的所在地
            item.put("baseId", f.getToBaseId());
            item.put("baseName", baseNames.get(f.getToBaseId()));
            item.put("fromBaseName", baseNames.get(f.getFromBaseId()));
            item.put("toBaseName", baseNames.get(f.getToBaseId()));
            timeline.add(item);
        }

        CatDeath deathQuery = new CatDeath();
        deathQuery.setCatId(catId);
        for (CatDeath death : catDeathMapper.selectCatDeathList(deathQuery))
        {
            Map<String, Object> item = newItem("死亡", death.getDeathDate(), death.getDoctor());
            item.put("title", death.getDeathType());
            item.put("content", death.getDeathReason());
            item.put("detail", death.getBodyDisposal());
            item.put("photos", death.getPhotos());
            item.put("recordId", death.getDeathId());
            putPlace(item, baseAt(death.getDeathDate(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        CatTnr tnrQuery = new CatTnr();
        tnrQuery.setCatId(catId);
        for (CatTnr t : catTnrMapper.selectCatTnrList(tnrQuery))
        {
            Map<String, Object> item = newItem("TNR", t.getCaptureTime(), t.getSurgeon());
            item.put("title", "抓捕 / 绝育手术");
            item.put("content", t.getCapturePoint());
            item.put("detail", t.getSurgeryRecord());
            item.put("recordId", t.getTnrId());
            putPlace(item, baseAt(t.getCaptureTime(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        CatRelease releaseQuery = new CatRelease();
        releaseQuery.setCatId(catId);
        for (CatRelease r : catReleaseMapper.selectCatReleaseList(releaseQuery))
        {
            Map<String, Object> item = newItem("放归", r.getReleaseDate(), r.getCreateBy());
            item.put("title", "放归 " + (r.getReleasePoint() == null ? "" : r.getReleasePoint()));
            item.put("content", r.getReleaseStatus());
            item.put("recordId", r.getReleaseId());
            putPlace(item, baseAt(r.getReleaseDate(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        CatAdoption adoptionQuery = new CatAdoption();
        adoptionQuery.setCatId(catId);
        for (CatAdoption a : catAdoptionMapper.selectCatAdoptionList(adoptionQuery))
        {
            Map<String, Object> item = newItem("领养", a.getAdoptionDate(), a.getCreateBy());
            item.put("title", "领养人：" + a.getAdopterName());
            item.put("content", a.getAdopterPhone());
            item.put("detail", a.getAdopterAddress());
            item.put("recordId", a.getAdoptionId());
            putPlace(item, baseAt(a.getAdoptionDate(), flowsAsc, currentBaseId), baseNames);
            timeline.add(item);
        }

        // 按时间倒序（最新在前；无时间的排最后；同一时刻保持原有类型顺序）
        // 注意：不能拿 String.valueOf(Date) 比较——Date.toString() 形如
        // "Thu Apr 01 13:40:00 CST 2026"，按字符串排会先比星期、再比英文月份，顺序全乱。
        timeline.sort((a, b) -> Long.compare(timelineMillis(b.get("time")), timelineMillis(a.get("time"))));
        return timeline;
    }

    /** 全部基地 id → 名称 */
    private Map<Long, String> baseNameMap()
    {
        Map<Long, String> map = new HashMap<>();
        for (CatBase b : catBaseMapper.selectCatBaseList(new CatBase()))
        {
            map.put(b.getBaseId(), b.getBaseName());
        }
        return map;
    }

    /**
     * 某条病历发生时猫咪所在的基地：取该时间点之前最后一次流转的转入基地；
     * 之前没有流转记录，就按档案当前基地兜底。
     */
    private Long baseAt(Date time, List<CatFlow> flowsAsc, Long fallbackBaseId)
    {
        if (time == null || flowsAsc == null)
        {
            return fallbackBaseId;
        }
        Long baseId = null;
        long t = time.getTime();
        for (CatFlow f : flowsAsc)
        {
            if (f.getOperateTime() == null)
            {
                continue;
            }
            if (f.getOperateTime().getTime() > t)
            {
                break;
            }
            if (f.getToBaseId() != null)
            {
                baseId = f.getToBaseId();
            }
        }
        return baseId != null ? baseId : fallbackBaseId;
    }

    private void putPlace(Map<String, Object> item, Long baseId, Map<Long, String> baseNames)
    {
        item.put("baseId", baseId);
        item.put("baseName", baseId == null ? null : baseNames.get(baseId));
    }

    /** 日期比较：空值排在最前（升序） */
    private static int compareTime(Date a, Date b)
    {
        long ta = a == null ? Long.MIN_VALUE : a.getTime();
        long tb = b == null ? Long.MIN_VALUE : b.getTime();
        return Long.compare(ta, tb);
    }

    /** 疫苗时间点：第几针、哪天打的、下次什么时候 */
    private List<Map<String, Object>> buildVaccineSummary(Long catId)
    {
        CatVaccine query = new CatVaccine();
        query.setCatId(catId);
        List<CatVaccine> vaccines = vaccineMapper.selectCatVaccineList(query);
        vaccines.sort((a, b) -> compareTime(a.getVaccineDate(), b.getVaccineDate()));
        List<Map<String, Object>> summary = new ArrayList<>();
        int no = 0;
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd");
        for (CatVaccine v : vaccines)
        {
            String type = StringUtils.isEmpty(v.getVaccineType()) ? "疫苗" : v.getVaccineType();
            boolean baseDose = CatImmunizationRule.isBaseDose(type);
            if (baseDose)
            {
                no++;
            }
            Map<String, Object> row = new HashMap<>();
            row.put("no", baseDose ? no : null);
            // 针次列直接给文案：基础免疫「第 N 针」，狂犬 / 加强针显示类型本身
            row.put("doseLabel", baseDose ? "第" + no + "针" : type);
            row.put("date", v.getVaccineDate() == null ? null : fmt.format(v.getVaccineDate()));
            row.put("type", v.getVaccineType());
            row.put("nextDate", v.getNextDate() == null ? null : fmt.format(v.getNextDate()));
            row.put("daysLeft", CatImmunizationRule.daysLeft(v.getNextDate()));
            row.put("responsible", v.getResponsible());
            row.put("sourceType", v.getSourceType());
            summary.add(row);
        }
        return summary;
    }

    /** 驱虫时间点：体内/体外各自第几次、哪天驱的、下次什么时候 */
    private List<Map<String, Object>> buildDewormSummary(Long catId)
    {
        CatDeworm query = new CatDeworm();
        query.setCatId(catId);
        List<CatDeworm> deworms = dewormMapper.selectCatDewormList(query);
        deworms.sort((a, b) -> compareTime(a.getDewormDate(), b.getDewormDate()));
        List<Map<String, Object>> summary = new ArrayList<>();
        int inNo = 0;
        int outNo = 0;
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd");
        for (CatDeworm dw : deworms)
        {
            boolean isOut = dw.getDewormType() != null && dw.getDewormType().contains("体外");
            int no = isOut ? ++outNo : ++inNo;
            Map<String, Object> row = new HashMap<>();
            row.put("no", no);
            row.put("noLabel", (isOut ? "体外第" : "体内第") + no + "次");
            row.put("dewormType", dw.getDewormType());
            row.put("date", dw.getDewormDate() == null ? null : fmt.format(dw.getDewormDate()));
            row.put("drug", dw.getDewormDrug());
            row.put("nextDate", dw.getNextDate() == null ? null : fmt.format(dw.getNextDate()));
            row.put("daysLeft", CatImmunizationRule.daysLeft(dw.getNextDate()));
            row.put("sourceType", dw.getSourceType());
            summary.add(row);
        }
        return summary;
    }

    /** 相册第一张（已按时间倒序）就是最新照片，用作头像/信息卡封面 */
    private String pickCoverUrl(List<CatPhoto> photos)
    {
        if (photos == null || photos.isEmpty())
        {
            return null;
        }
        for (CatPhoto p : photos)
        {
            if ("2".equals(p.getFileType()))
            {
                continue;
            }
            return StringUtils.isNotEmpty(p.getThumbUrl()) ? p.getThumbUrl() : p.getFileUrl();
        }
        return null;
    }

    /**
     * 取时间线条目时间的时间戳（毫秒），空值或非日期类型返回 Long.MIN_VALUE（倒序时落到最末）
     */
    private static long timelineMillis(Object value)
    {
        if (value instanceof Date)
        {
            return ((Date) value).getTime();
        }
        if (value instanceof Number)
        {
            return ((Number) value).longValue();
        }
        return Long.MIN_VALUE;
    }

    private Map<String, Object> newItem(String type, Date time, String operator)
    {
        Map<String, Object> item = new HashMap<>();
        item.put("type", type);
        item.put("time", time);
        item.put("operator", operator);
        return item;
    }

    /**
     * 批量取二维码（二维码卡片打印用，列表接口不返回 qr_code 以控制响应体积）
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:query')")
    @GetMapping("/qrcodes")
    public AjaxResult qrcodes(@RequestParam("catIds") Long[] catIds)
    {
        if (catIds == null || catIds.length == 0)
        {
            return success(new ArrayList<>());
        }
        List<CatProfile> list = catProfileMapper.selectQrCodeByIds(catIds);
        List<Map<String, Object>> result = new ArrayList<>();
        for (CatProfile p : list)
        {
            Map<String, Object> item = new HashMap<>();
            item.put("catId", p.getCatId());
            item.put("archiveNo", p.getArchiveNo());
            item.put("catName", p.getCatName());
            // 按当前访问地址实时画，不用库里那张（换端口后老图指向的是旧地址）
            item.put("qrCode", catIdService.encodeQrCode(p.getArchiveNo()));
            result.add(item);
        }
        return success(result);
    }

    /**
     * 猫咪信息卡打印数据（含二维码、最近疫苗/送医/诊断/用药）
     */
    @GetMapping("/cards")
    public AjaxResult cards(@RequestParam("catIds") Long[] catIds)
    {
        if (catIds == null || catIds.length == 0)
        {
            return success(new ArrayList<>());
        }
        List<com.ruoyi.cat.domain.CatCardVo> cards = catProfileMapper.selectCardsByIds(catIds);
        Map<Long, String> medicationTexts = buildCardMedicationText(catIds);
        for (com.ruoyi.cat.domain.CatCardVo card : cards)
        {
            // 打印时现画：贴纸上的码必须是「打印这一刻」的访问地址
            card.setQrCode(catIdService.encodeQrCode(card.getArchiveNo()));
            card.setMedicationText(medicationTexts.get(card.getCatId()));
        }
        return success(cards);
    }

    /**
     * 信息卡「用药」栏文案：每味药一行，带剂量、给药方式、给药时段。
     * <p>
     * 取数分两级：优先「进行中的处方」（医生开的给药方案就存在这里，含早/中/晚），
     * 没有处方（老数据、或只开单没开方）才回落到用药台账，按药名归并。
     * 只拼日期+药名的老口径在卡面上看不出「一天几次、怎么吃」，护士照着卡片没法喂药。
     */
    private Map<Long, String> buildCardMedicationText(Long[] catIds)
    {
        Map<Long, List<String>> lines = new HashMap<>();
        // 已收录的药名，同一只猫同一味药不重复（多张历史处方只留最新的那张）
        Map<Long, List<String>> picked = new HashMap<>();

        for (Map<String, Object> row : catProfileMapper.selectCardPrescriptionLines(catIds))
        {
            Long catId = toLong(row.get("catId"));
            String drug = text(row.get("drugName"));
            if (catId == null || drug.isEmpty())
            {
                continue;
            }
            List<String> drugs = picked.computeIfAbsent(catId, k -> new ArrayList<>());
            if (drugs.contains(drug))
            {
                continue;
            }
            drugs.add(drug);
            lines.computeIfAbsent(catId, k -> new ArrayList<>())
                 // 只写医生填的剂量：库存扣减量（×0.4ml）是内部数据，卡片上不体现
                 // 末尾带疗程天数，护理人员一眼知道还要吃几天
                 .add(joinLine(drug, dosageText(text(row.get("dosage"))),
                               text(row.get("administration")), text(row.get("periods")),
                               intervalText(row.get("intervalDays")),
                               daysText(row.get("itemDays"), row.get("days"))));
        }

        // 兜底：没有处方的猫，用最近用药台账按药名归并，时段合并成「早,晚」
        Map<Long, Map<String, LedgerLine>> ledger = new HashMap<>();
        for (Map<String, Object> row : catProfileMapper.selectCardMedicationLines(catIds))
        {
            Long catId = toLong(row.get("catId"));
            String drug = text(row.get("drugName"));
            if (catId == null || drug.isEmpty() || lines.containsKey(catId))
            {
                continue;
            }
            Map<String, LedgerLine> byDrug = ledger.computeIfAbsent(catId, k -> new java.util.LinkedHashMap<>());
            LedgerLine line = byDrug.get(drug);
            if (line == null)
            {
                line = new LedgerLine(drug, shortDate(row.get("useDate")), text(row.get("dosage")),
                                      text(row.get("administration")));
                byDrug.put(drug, line);
            }
            line.addPeriod(text(row.get("timePeriod")));
        }
        for (Map.Entry<Long, Map<String, LedgerLine>> e : ledger.entrySet())
        {
            List<String> list = new ArrayList<>();
            for (LedgerLine line : e.getValue().values())
            {
                list.add(line.render());
            }
            lines.put(e.getKey(), list);
        }
        Map<Long, String> result = new HashMap<>();
        for (Map.Entry<Long, List<String>> e : lines.entrySet())
        {
            result.put(e.getKey(), String.join("\n", e.getValue()));
        }
        return result;
    }

    /** 用药台账归并用的一行：同一天早/晚各一条记录，要合并成「早,晚」一行 */
    private static class LedgerLine
    {
        private final String drug;
        private final String date;
        private final String dosage;
        private final String administration;
        private final List<String> periods = new ArrayList<>();

        LedgerLine(String drug, String date, String dosage, String administration)
        {
            this.drug = drug;
            this.date = date;
            this.dosage = dosage;
            this.administration = administration;
        }

        void addPeriod(String period)
        {
            if (period != null && !period.isEmpty() && !periods.contains(period))
            {
                periods.add(period);
            }
        }

        String render()
        {
            return joinLine(date, drug, dosageText(dosage), administration, String.join(",", periods));
        }
    }

    /** 把非空片段用空格连成一行，中间不留空档 */
    private static String joinLine(String... parts)
    {
        StringBuilder sb = new StringBuilder();
        for (String p : parts)
        {
            if (p == null || p.isEmpty())
            {
                continue;
            }
            if (sb.length() > 0)
            {
                sb.append(' ');
            }
            sb.append(p);
        }
        return sb.toString();
    }

    /** 剂量原样输出：医生写什么卡片就显示什么，不加「每次」前缀（一天两次时单次量并不固定） */
    private static String dosageText(String dosage)
    {
        return dosage == null ? "" : dosage.trim();
    }

    /** 疗程天数：这味药单独设过天数就用自己的，没设就用处方总天数 */
    private static String daysText(Object itemDays, Object rxDays)
    {
        Object days = itemDays != null ? itemDays : rxDays;
        if (days == null)
        {
            return "";
        }
        String text = String.valueOf(days).trim();
        if (text.isEmpty() || "0".equals(text))
        {
            return "";
        }
        return "共" + text + "天";
    }

    /** 间隔用药标出来，避免按「每天」去理解卡片 */
    private static String intervalText(Object intervalDays)
    {
        if (intervalDays == null)
        {
            return "";
        }
        try
        {
            int interval = Integer.parseInt(String.valueOf(intervalDays).trim());
            return interval > 1 ? "每" + interval + "天1次" : "";
        }
        catch (NumberFormatException e)
        {
            return "";
        }
    }

    private String shortDate(Object date)
    {
        if (date == null)
        {
            return "";
        }
        String s = String.valueOf(date);
        // java.sql.Date 的 toString 就是 yyyy-MM-dd，取月-日
        return s.length() >= 10 ? s.substring(5, 10) : s;
    }

    private String text(Object value)
    {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private Long toLong(Object value)
    {
        if (value == null)
        {
            return null;
        }
        return value instanceof Number ? ((Number) value).longValue() : Long.valueOf(String.valueOf(value));
    }

    /**
     * 归档（离世 / 放归 / 领养后不再出现在在养列表）
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:edit')")
    @Log(title = "猫咪档案", businessType = BusinessType.UPDATE)
    @PostMapping("/archive/{catId}")
    public AjaxResult archiveCat(@PathVariable("catId") Long catId)
    {
        return toAjax(catIdService.archiveCatProfile(catId));
    }

    /**
     * 取消归档
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:edit')")
    @Log(title = "猫咪档案", businessType = BusinessType.UPDATE)
    @PostMapping("/unarchive/{catId}")
    public AjaxResult unarchiveCat(@PathVariable("catId") Long catId)
    {
        return toAjax(catIdService.unarchiveCatProfile(catId));
    }

    /**
     * 导出单猫档案 PDF（完整病历、流转、用药、疫苗、标签、死亡记录）
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:query')")
    @Log(title = "猫咪档案", businessType = BusinessType.EXPORT)
    @GetMapping("/pdf/{catId}")
    public void exportPdf(@PathVariable("catId") Long catId, HttpServletResponse response) throws Exception
    {
        CatProfile profile = catIdService.selectCatProfileById(catId);
        String fileName = "猫咪档案_" + (profile == null ? catId : profile.getArchiveNo()) + ".pdf";
        byte[] data = catArchivePdfService.build(catId);
        response.reset();
        response.setContentType("application/pdf;charset=UTF-8");
        response.setHeader("Content-Disposition",
            "attachment; filename=\"" + java.net.URLEncoder.encode(fileName, "UTF-8").replaceAll("\\+", "%20") + "\"");
        response.setHeader("Content-Length", String.valueOf(data.length));
        response.getOutputStream().write(data);
        response.getOutputStream().flush();
    }

    @PreAuthorize("@ss.hasPermi('cat:profile:list')")
    @GetMapping("/list")
    public TableDataInfo list(CatProfile catId)
    {
        // 病房筛选下拉里的「未分配病房」用 wardId=0 表示，转成「ward_id is null」
        if (catId.getWardId() != null && catId.getWardId() == 0L)
        {
            catId.setWardId(null);
            catId.setWardUnassigned(Boolean.TRUE);
        }
        applyWardScope(catId);
        startPage();
        List<CatProfile> list = catIdService.selectCatProfileList(catId);
        return getDataTable(list);
    }

    /**
     * 助理按病房授权限定可见范围（需求文档 15：助理分别管理不同病房）
     * 超管、管理员、医生不受限制；助理只有配置了病房授权才收敛范围。
     */
    private void applyWardScope(CatProfile query)
    {
        if (!catWardAuthService.isWardScopedUser())
        {
            return;
        }
        List<Long> wardIds = catWardAuthService.selectWardIdsByUserId(SecurityUtils.getUserId());
        query.setWardIds(wardIds.toArray(new Long[0]));
        query.setWardScope(Boolean.TRUE);
    }

    @PreAuthorize("@ss.hasPermi('cat:profile:export')")
    @Log(title = "猫咪档案", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public void export(HttpServletResponse response, CatProfile catId)
    {
        List<CatProfile> list = catIdService.selectCatProfileList(catId);
        ExcelUtil<CatProfile> util = new ExcelUtil<CatProfile>(CatProfile.class);
        util.exportExcel(response, list, "猫咪档案数据");
    }

    @PreAuthorize("@ss.hasPermi('cat:profile:query')")
    @GetMapping(value = "/{catId}")
    public AjaxResult getInfo(@PathVariable("catId") Long catId)
    {
        return success(catIdService.selectCatProfileById(catId));
    }

    @PreAuthorize("@ss.hasPermi('cat:profile:add')")
    @Log(title = "猫咪档案", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody CatProfile catId)
    {
        // 与 Service 的默认值保持一致，避免「默认在养但没选基地」绕过校验
        if (StringUtils.isEmpty(catId.getStatus()))
        {
            catId.setStatus("1");
        }
        checkStatusLocation(catId);
        // 返回新档案的 catId：前端建档后要直接跳去打印笼位信息卡，需要知道是哪只
        int rows = catIdService.insertCatProfile(catId);
        return rows > 0 ? AjaxResult.success("新增成功", catId.getCatId()) : AjaxResult.error();
    }

    @PreAuthorize("@ss.hasPermi('cat:profile:edit')")
    @Log(title = "猫咪档案", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody CatProfile catId)
    {
        checkStatusLocation(catId);
        return toAjax(catIdService.updateCatProfile(catId));
    }

    /**
     * 状态与所在位置的对应校验：状态要能落到具体基地 / 具体医院。
     *
     * <p>1在养、2基地内治疗中 → 必须选所在基地；3外送医院治疗中 → 必须填医院名称。
     * 4~8（已放归 / 已领养 / 已离世 / TNR治疗中 / 姑息照料）不要求。
     * 只作用于档案表单入口，流转、转诊等内部更新不受影响。</p>
     */
    private void checkStatusLocation(CatProfile catProfile)
    {
        String status = catProfile.getStatus();
        if (StringUtils.isEmpty(status))
        {
            // 未提交状态视为不修改状态，不做校验
            return;
        }
        if ("1".equals(status) || "2".equals(status))
        {
            if (catProfile.getBaseId() == null)
            {
                String label = "1".equals(status) ? "在养" : "基地内治疗中";
                throw new ServiceException("状态为「" + label + "」时，必须选择猫咪当前所在基地");
            }
        }
        else if ("3".equals(status))
        {
            if (StringUtils.isEmpty(catProfile.getHospitalName()))
            {
                throw new ServiceException("状态为「外送医院治疗中」时，必须填写外送的医院名称");
            }
            return;
        }
        // 已不在外送状态：清掉上一段的医院名，避免状态改回后详情里还挂着旧医院
        catProfile.setHospitalName("");
    }

    /**
     * 外送医院候选：取档案与转诊记录里用过的医院名（去重），供表单下拉选择，也允许输入新医院
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:list')")
    @GetMapping("/hospitalOptions")
    public AjaxResult hospitalOptions()
    {
        return success(catIdService.selectHospitalOptions());
    }

    /**
     * 品种候选：档案里用过的品种去重，供列表筛选下拉使用（也能直接输入新词）
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:list')")
    @GetMapping("/breedOptions")
    public AjaxResult breedOptions()
    {
        return success(catProfileMapper.selectBreedOptions());
    }

    /**
     * 按病房统计在册猫咪数
     * <p>
     * 列表页「所在病房」筛选下拉里显示成「治疗病房1号（3）」，让护士一眼看到每个病房有多少只。
     * 口径与列表默认一致（未删除、不限状态），助理账号按病房授权收敛。
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:list')")
    @GetMapping("/wardStats")
    public AjaxResult wardStats()
    {
        if (catWardAuthService.isWardScopedUser())
        {
            List<Long> wardIds = catWardAuthService.selectWardIdsByUserId(SecurityUtils.getUserId());
            return success(catProfileMapper.selectWardStats(wardIds.toArray(new Long[0]), true));
        }
        return success(catProfileMapper.selectWardStats(null, false));
    }

    @PreAuthorize("@ss.hasPermi('cat:profile:remove')")
    @Log(title = "猫咪档案", businessType = BusinessType.DELETE)
    @DeleteMapping("/{catIds}")
    public AjaxResult remove(@PathVariable Long[] catIds)
    {
        return toAjax(catIdService.deleteCatProfileByIds(catIds));
    }

    /**
     * 重新生成单只猫咪二维码
     *
     * <p>直接返回新二维码（Base64）、扫码链接与「内容是否变化」标志，前端据此就地刷新，
     * 不需要再发一次详情查询。</p>
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:edit')")
    @Log(title = "猫咪档案", businessType = BusinessType.UPDATE)
    @PostMapping("/qrcode/{catId}")
    public AjaxResult regenerateQrCode(@PathVariable("catId") Long catId)
    {
        Map<String, Object> data = catIdService.regenerateQrCode(catId);
        return data == null ? AjaxResult.error("猫咪档案不存在") : AjaxResult.success("二维码已生成", data);
    }

    /**
     * 批量补码：为所有猫咪重新生成二维码（历史数据迁移用）
     */
    @PreAuthorize("@ss.hasPermi('cat:profile:edit')")
    @Log(title = "猫咪档案", businessType = BusinessType.UPDATE)
    @PostMapping("/qrcode/batch")
    public AjaxResult regenerateAllQrCode()
    {
        int count = catIdService.regenerateAllQrCode();
        return success("已为 " + count + " 只猫咪生成二维码");
    }
}
