package org.asura.multi.datasource.transaction.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import org.asura.multi.datasource.transaction.dao.entity.PlatformSalaryItem;
import org.asura.multi.datasource.transaction.dao.mapper.PlatformSalaryItemMapper;
import org.asura.multi.datasource.transaction.exception.ResourceNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 薪资项定义表的服务。
 *
 * <p>原实现是 {@code IPlatformSalaryItemService} 接口 + {@code PlatformSalaryItemServiceImpl}，
 * 只有一份实现、没有第二个实现者，按本仓库约定合并成一个类。
 *
 * <p>更重要的是修了一个 <b>{@code @Transactional} 的经典错误</b>：原 {@code addItem()} 是这样写的——
 * <pre>
 * &#64;Transactional(rollbackFor = Exception.class)
 * public boolean addItem() throws Exception {
 *     try {
 *         save(item);
 *         throw new Exception();
 *     } catch (Exception e) {
 *         e.printStackTrace();   // 异常在这里被吞掉
 *     }
 *     return true;               // 方法正常返回，事务照常提交
 * }
 * </pre>
 * 方法自己把异常吃掉了，Spring 看到的是"正常返回"，于是照常提交——**回滚从来没生效过**。
 * 现在失败路径直接把异常抛出去，由 {@code @Transactional} 决定回滚。
 */
@Service
public class PlatformSalaryItemService extends ServiceImpl<PlatformSalaryItemMapper, PlatformSalaryItem> {

    /** 与 {@code item_code varchar(20)} 对齐，超长在入库前挡掉，不等 MySQL 报 Data too long。 */
    static final int ITEM_CODE_MAX_LENGTH = 20;

    /** 与 {@code item_name varchar(200)} 对齐。 */
    static final int ITEM_NAME_MAX_LENGTH = 200;

    /** 写入一条薪资项，正常提交。 */
    @Transactional(rollbackFor = Exception.class)
    public PlatformSalaryItem create(String itemCode, String itemName) {
        itemCode = normalise(itemCode);
        itemName = normalise(itemName);
        requireLength("itemCode", itemCode, ITEM_CODE_MAX_LENGTH, true);
        requireLength("itemName", itemName, ITEM_NAME_MAX_LENGTH, false);
        PlatformSalaryItem item = new PlatformSalaryItem();
        item.setItemCode(itemCode);
        item.setItemName(itemName);
        save(item);
        // 回读一次：create_time / version / is_active 都是数据库默认值，
        // 直接用内存里的对象返回会是一串 null，看起来像没写进去
        return getById(item.getId());
    }

    /**
     * 写入后立刻抛异常，用来验证事务确实回滚。
     *
     * @throws IllegalStateException 每次都抛，调用方应按失败处理
     */
    @Transactional(rollbackFor = Exception.class)
    public void createAndFail(String itemCode, String itemName) {
        create(itemCode, itemName);
        throw new IllegalStateException("模拟业务失败：写入后抛异常，事务应回滚");
    }

    /**
     * 按 itemCode 改名。
     *
     * @throws IllegalArgumentException 编码不存在时抛出——原实现直接解引用查询结果，
     *                                  传一个不存在的编码会得到 NullPointerException，日志里看不出是"没这条数据"
     */
    @Transactional(rollbackFor = Exception.class)
    public void rename(String itemCode, String newName) {
        itemCode = normalise(itemCode);
        newName = normalise(newName);
        requireLength("itemCode", itemCode, ITEM_CODE_MAX_LENGTH, true);
        requireLength("itemName", newName, ITEM_NAME_MAX_LENGTH, false);
        PlatformSalaryItem item = getByItemCode(itemCode);
        if (item == null) {
            throw new ResourceNotFoundException("薪资项不存在：" + itemCode);
        }
        item.setItemName(newName);
        // updateById 走的是乐观锁：并发改名时 version 对不上，UPDATE 影响 0 行而**不报错**。
        // 原实现忽略返回值，于是"改名字失败"表现得和成功一模一样，调用方以为改成功了
        if (!updateById(item)) {
            throw new OptimisticLockingFailureException(
                    "薪资项已被并发修改，请重试：itemCode=" + itemCode + "，version=" + item.getVersion());
        }
    }

    /**
     * 改名后抛异常，用来验证更新也被回滚。
     *
     * @throws IllegalStateException 每次都抛
     */
    @Transactional(rollbackFor = Exception.class)
    public void renameAndFail(String itemCode, String newName) {
        rename(itemCode, newName);
        throw new IllegalStateException("模拟业务失败：更新后抛异常，事务应回滚");
    }

    /**
     * 长度与必填校验。
     *
     * <p>{@code item_code}/{@code item_name} 都是 {@code varchar}，超长时 MySQL 抛
     * {@code Data too long for column}，应用层表现为 500——这是客户端能自己改的错误。
     *
     * @param required 是否必填（编码必填，名称允许为空）
     */
    /**
     * 去掉首尾空白，{@code null} 原样返回。
     *
     * <p>{@code item_code} 上有 {@code uk_platform_salary_item_code}，而 {@code " SA-1 "} 与 {@code "SA-1"}
     * 在唯一索引眼里是两个值——不做这一步，同一个编码能建两条、改名只改得动带空格那条、
     * 无空格那条查不到。只 trim，不做大小写折叠（编码是否大小写敏感是业务规则）。
     * 入口选在这里：Controller 的 5 个入口、{@code MysqlService}、{@code AggregateService}
     * 最后都汇到这个类的三个方法。
     */
    private static String normalise(String value) {
        return value == null ? null : value.trim();
    }

    private static void requireLength(String field, String value, int max, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new IllegalArgumentException(field + " 不能为空");
            }
            return;
        }
        if (value.length() > max) {
            throw new IllegalArgumentException(field + " 长度不能超过 " + max + "，实际 " + value.length());
        }
    }

    /** 按 itemCode 查询，找不到返回 {@code null}。 */
    public PlatformSalaryItem getByItemCode(String itemCode) {
        itemCode = normalise(itemCode);
        return getOne(Wrappers.<PlatformSalaryItem>lambdaQuery().eq(PlatformSalaryItem::getItemCode, itemCode));
    }
}
