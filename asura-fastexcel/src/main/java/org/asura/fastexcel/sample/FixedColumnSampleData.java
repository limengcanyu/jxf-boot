package org.asura.fastexcel.sample;

import org.asura.fastexcel.vo.FixedFieldObjectRespVO;

import java.util.ArrayList;
import java.util.List;

/**
 * 固定列导出的示例数据。
 *
 * <p>原来这两条演示数据写在 {@link FixedFieldObjectRespVO#getFixedFieldObjectRespVOList()} 里，
 * VO 自己造自己的假数据——一个纯数据载体不应该知道"示例长什么样"。
 */
public final class FixedColumnSampleData {

    private FixedColumnSampleData() {
    }

    public static List<FixedFieldObjectRespVO> rows() {
        List<FixedFieldObjectRespVO> rows = new ArrayList<>();

        FixedFieldObjectRespVO first = new FixedFieldObjectRespVO();
        first.setProject("project001");
        first.setStage("stage001");
        first.setIdentifier("bli001");
        rows.add(first);

        FixedFieldObjectRespVO second = new FixedFieldObjectRespVO();
        second.setProject("project002");
        second.setStage("stage002");
        second.setIdentifier("bli002");
        rows.add(second);

        return rows;
    }
}
