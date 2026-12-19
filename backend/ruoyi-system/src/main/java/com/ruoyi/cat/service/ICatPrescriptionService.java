package com.ruoyi.cat.service;

import java.util.List;
import com.ruoyi.cat.domain.CatPrescription;

/**
 * 用药处方 服务层
 * <p>
 * 处方是医生开的用药方案（几味药、几个时间段、连吃几天），保存时展开成
 * 「天 × 时段 × 药」的用药记录明细，助理照着执行打卡。助理只能看、不能开方改方。
 *
 * @author ruoyi
 */
public interface ICatPrescriptionService
{
    CatPrescription selectCatPrescriptionById(Long prescriptionId);

    /** 按诊断单取处方（编辑诊断时回显） */
    CatPrescription selectByDiagnosisId(Long diagnosisId);

    List<CatPrescription> selectCatPrescriptionList(CatPrescription query);

    /** 这只猫当前进行中的处方（带明细），复诊弹窗用 */
    List<CatPrescription> selectActiveWithItems(Long catId);

    /**
     * 保存复诊新方案前，把这只猫其它进行中的旧处方全部停用（未打卡任务撤掉，已完成保留）。
     * 复诊里选中的药由新处方接续，没选中的视为停掉。
     *
     * @param catId              猫咪id
     * @param keepPrescriptionId 本次正在保存的处方id（编辑已有诊断时排除自己），没有传 null
     */
    void stopOtherActivePrescriptions(Long catId, Long keepPrescriptionId);

    /**
     * 保存处方（新增或修改）
     * <p>
     * 修改时只重建「今天及以后、尚未完成打卡」的用药明细，
     * 已完成的记录一律不动，并写入变更留痕。
     *
     * @return 处方id
     */
    Long saveCatPrescription(CatPrescription prescription);

    /** 停用处方：不再出现在待打卡里，未执行的明细清掉 */
    void stopCatPrescription(Long prescriptionId);

    /**
     * 改诊断时把用药全部删光：停掉原处方，未打卡的用药明细一并撤掉
     * <p>
     * 和 {@link #stopCatPrescription} 的区别：这里已经不重复校验医生身份
     * （调用方是「修改诊断」，权限由 cat:diagnosis:edit 控制），
     * 留痕写「清空」而不是「停用」，方便医生回头看出这单是把药删了、不是主动停药。
     */
    void stopPrescriptionByDiagnosisClear(Long prescriptionId);

    /** 删除处方（软删），未执行的明细一起清掉 */
    void deleteCatPrescription(Long prescriptionId);
}
