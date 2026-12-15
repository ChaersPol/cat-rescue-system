package com.ruoyi.cat.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;
import com.ruoyi.cat.domain.CatProfile;

/**
 * 猫咪档案 数据层
 * 
 * @author ruoyi
 */
public interface CatProfileMapper
{
    public CatProfile selectCatProfileById(Long catId);

    /**
     * 按档案编号精确查询（用于唯一性校验 / 扫码）
     */
    public CatProfile selectByArchiveNo(String archiveNo);

    public List<CatProfile> selectCatProfileList(CatProfile catProfile);

    /** 建档查重：正式名字或别名相同（可排除自己），返回给前端二次确认 */
    public List<CatProfile> selectNameDuplicates(@Param("catName") String catName,
                                                 @Param("alias") String alias,
                                                 @Param("excludeCatId") Long excludeCatId);

    public int insertCatProfile(CatProfile catProfile);

    public int updateCatProfile(CatProfile catProfile);

    public int deleteCatProfileById(Long catId);

    public int deleteCatProfileByIds(Long[] catIds);

    /**
     * 归档猫咪
     */
    public int archiveCatProfile(Long catId);

    /**
     * 批量删除猫咪标签关联
     */
    public int deleteCatTagByCatId(Long catId);

    /**
     * 查询某只猫咪的标签名称（用于档案 PDF 导出）
     */
    public java.util.List<String> selectTagNamesByCatId(Long catId);

    /**
     * 查询某只猫咪的标签 id（用于编辑档案时回填已选标签）
     */
    public Long[] selectTagIdsByCatId(Long catId);

    /**
     * 按 id 批量查询二维码（列表接口为控制体积不返回 qr_code，打印卡片时按需取）
     */
    public List<CatProfile> selectQrCodeByIds(Long[] catIds);

    /**
     * 按 id 批量查询「猫咪信息卡」打印所需数据
     * 含二维码、最近疫苗、最近送医、最近诊断、最近用药，一次查全
     */
    public List<com.ruoyi.cat.domain.CatCardVo> selectCardsByIds(Long[] catIds);

    /**
     * 信息卡「用药」栏：进行中处方的用药明细（含剂量、给药方式、时段、数量单位）
     *
     * @param catIds 猫咪 id 集合
     * @return 每味药一行，按处方 id 倒序（新的在前）
     */
    public List<java.util.Map<String, Object>> selectCardPrescriptionLines(@Param("catIds") Long[] catIds);

    /**
     * 信息卡「用药」栏兜底：没有处方时按用药台账的最近记录汇总
     *
     * @param catIds 猫咪 id 集合
     * @return 用药台账行，按用药日期倒序
     */
    public List<java.util.Map<String, Object>> selectCardMedicationLines(@Param("catIds") Long[] catIds);

    /**
     * 更新归档状态（0 未归档 1 已归档）
     */
    public int updateArchived(@Param("catId") Long catId, @Param("archived") String archived);

    /**
     * 批量新增猫咪标签关联
     */
    public int batchCatTag(@Param("catId") Long catId, @Param("tagIds") Long[] tagIds);

    /**
     * 清空猫咪所在病房（外送医院、离世等场景）
     */
    public int clearCatWard(Long catId);

    /**
     * 清空猫咪所在基地与病房（领养、放归等离开基地场景）
     */
    public int clearCatLocation(Long catId);

    /**
     * 清空外送医院名称（医院返回/治愈返回等场景）
     */
    public int clearCatHospital(Long catId);

    /**
     * 查询历史使用过的外送医院名称（档案 + 转诊记录），供表单下拉选择
     */
    public List<String> selectHospitalOptions();

    /**
     * 查询历史使用过的品种（去重），供筛选下拉选择
     */
    public List<String> selectBreedOptions();

    /**
     * 查询已满指定岁数、仍在册的老龄猫（出生日期为空的不算）
     * <p>
     * 「满 7 岁」这类关注提醒用：出生日期实时算，到期自然命中，不需要人工标记老龄。
     */
    public List<CatProfile> selectSeniorCats(@Param("years") int years);

    /**
     * 按病房统计在册猫咪数（筛选下拉显示「病房名（N）」）
     *
     * @param wardIds   助理授权的病房范围；wardScope=false 时忽略
     * @param wardScope 是否按病房授权收敛（助理账号为 true）
     */
    public List<java.util.Map<String, Object>> selectWardStats(@Param("wardIds") Long[] wardIds,
                                                              @Param("wardScope") boolean wardScope);
}
