package org.asura.fastexcel.sample;

import org.asura.common.vo.DynamicFieldObjectQuantityRespVO;
import org.asura.common.vo.DynamicFieldObjectRespVO;

import java.util.List;

/**
 * 动态列导出用的演示数据。
 *
 * <p>这些数字是假的，只为了让 {@code /export/export-excel} 在没有数据库的情况下也能点开看效果。
 * 真实业务里这批数据来自 BOM 查询，不应该出现在公共模块的 VO 里。</p>
 */
public final class DynamicColumnSampleData {

    private DynamicColumnSampleData() {
    }

    private static DynamicFieldObjectQuantityRespVO quantity(String bodyNumber, int quantity) {
        DynamicFieldObjectQuantityRespVO vo = new DynamicFieldObjectQuantityRespVO();
        vo.setBodyNumber(bodyNumber);
        vo.setQuantity(quantity);
        return vo;
    }

    private static DynamicFieldObjectRespVO row(String project, String stage, String identifier,
                                                List<DynamicFieldObjectQuantityRespVO> quantities) {
        DynamicFieldObjectRespVO vo = new DynamicFieldObjectRespVO();
        vo.setProject(project);
        vo.setStage(stage);
        vo.setIdentifier(identifier);
        vo.setBiwSysVehicleBomQuantityList(quantities);
        return vo;
    }

    /**
     * 两行演示数据，动态列合起来是 biw001 ~ biw004。
     *
     * @return 数据行
     */
    public static List<DynamicFieldObjectRespVO> biwSysVehicleBomRows() {
        return List.of(
                row("project001", "stage001", "bli001", List.of(
                        quantity("biw001", 1),
                        quantity("biw003", 3),
                        quantity("biw002", 2),
                        quantity("biw004", 4))),
                row("project002", "stage002", "bli002", List.of(
                        quantity("biw001", 5),
                        quantity("biw002", 6),
                        quantity("biw003", 7))));
    }

}