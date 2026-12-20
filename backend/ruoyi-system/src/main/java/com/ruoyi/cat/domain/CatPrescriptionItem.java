package com.ruoyi.cat.domain;

import java.util.ArrayList;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.ruoyi.common.utils.StringUtils;

/**
 * 处方明细（一味药一行）
 * <p>
 * timePeriods 存该药的给药时段，逗号分隔（如「早,晚」）。同一种药可能早晚各一次，
 * 所以时段是明细上的属性，不拆成多行。
 *
 * @author ruoyi
 */
public class CatPrescriptionItem
{
    /** 明细id */
    private Long itemId;
    /** 处方id */
    private Long prescriptionId;
    /** 药品名称 */
    private String drugName;
    /** 剂量 */
    private String dosage;
    /** 给药方式 */
    private String administration;
    /** 时间段（逗号分隔：早,中,晚） */
    private String timePeriods;
    /**
     * 本药连用天数，null 表示沿用处方天数。
     * <p>
     * 一次就诊常同时开几种药，疗程并不相同（抗生素 5 天、营养支持 15 天），
     * 而处方上的 days 只有一个值，所以天数需要能按行覆盖。
     */
    private Integer days;
    /**
     * 用药间隔天数：1 表示每天（默认），2 表示每 2 天一次。
     * <p>
     * 有些药不是逐天吃，而是隔几天用一次。间隔放在明细上，同一处方里
     * 不同药可以有各自的间隔；用药日当天仍按 timePeriods 打卡。
     */
    private Integer intervalDays;
    /** 开始日期：每味药可单独指定，null 表示跟随处方开始日期 */
    @JsonFormat(pattern = "yyyy-MM-dd", timezone = "GMT+8")
    private java.util.Date startDate;
    /**
     * 续方前原疗程总天数（仅复诊沿用旧药时有值）。
     * <p>
     * days 存的是续开后的总天数（原天数 + 追加天数），费用只按新增的
     * days - priorDays 计算，不重复收之前疗程的钱。
     */
    private Integer priorDays;
    /** 用法说明 */
    private String usageNote;
    /** 排序 */
    private Integer sort;
    /** 关联物资 id：打卡完成时按每次用量扣库存 */
    private Long materialId;
    /** 物资名称快照 */
    private String materialName;
    /** 每次用量（库存单位），每次打卡完成扣一次 */
    private java.math.BigDecimal stockQty;

    /** 把「早,晚」拆成列表，空值返回空列表（展开用药明细时逐个时段生成记录） */
    public List<String> periodList()
    {
        List<String> periods = new ArrayList<>();
        if (StringUtils.isEmpty(timePeriods))
        {
            return periods;
        }
        for (String part : timePeriods.split(","))
        {
            String p = part == null ? "" : part.trim();
            if (!p.isEmpty() && !periods.contains(p))
            {
                periods.add(p);
            }
        }
        return periods;
    }

    public Long getItemId()
    {
        return itemId;
    }

    public void setItemId(Long itemId)
    {
        this.itemId = itemId;
    }

    public Long getPrescriptionId()
    {
        return prescriptionId;
    }

    public void setPrescriptionId(Long prescriptionId)
    {
        this.prescriptionId = prescriptionId;
    }

    public String getDrugName()
    {
        return drugName;
    }

    public void setDrugName(String drugName)
    {
        this.drugName = drugName;
    }

    public String getDosage()
    {
        return dosage;
    }

    public void setDosage(String dosage)
    {
        this.dosage = dosage;
    }

    public String getAdministration()
    {
        return administration;
    }

    public void setAdministration(String administration)
    {
        this.administration = administration;
    }

    public String getTimePeriods()
    {
        return timePeriods;
    }

    public void setTimePeriods(String timePeriods)
    {
        this.timePeriods = timePeriods;
    }

    public Integer getDays()
    {
        return days;
    }

    public void setDays(Integer days)
    {
        this.days = days;
    }

    public Integer getIntervalDays()
    {
        return intervalDays;
    }

    public void setIntervalDays(Integer intervalDays)
    {
        this.intervalDays = intervalDays;
    }

    public java.util.Date getStartDate()
    {
        return startDate;
    }

    public void setStartDate(java.util.Date startDate)
    {
        this.startDate = startDate;
    }

    public Integer getPriorDays()
    {
        return priorDays;
    }

    public void setPriorDays(Integer priorDays)
    {
        this.priorDays = priorDays;
    }

    public String getUsageNote()
    {
        return usageNote;
    }

    public void setUsageNote(String usageNote)
    {
        this.usageNote = usageNote;
    }

    public Integer getSort()
    {
        return sort;
    }

    public void setSort(Integer sort)
    {
        this.sort = sort;
    }

    public Long getMaterialId()
    {
        return materialId;
    }

    public void setMaterialId(Long materialId)
    {
        this.materialId = materialId;
    }

    public String getMaterialName()
    {
        return materialName;
    }

    public void setMaterialName(String materialName)
    {
        this.materialName = materialName;
    }

    public java.math.BigDecimal getStockQty()
    {
        return stockQty;
    }

    public void setStockQty(java.math.BigDecimal stockQty)
    {
        this.stockQty = stockQty;
    }
}
