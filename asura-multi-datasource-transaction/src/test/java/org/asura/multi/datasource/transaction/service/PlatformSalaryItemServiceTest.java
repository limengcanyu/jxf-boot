package org.asura.multi.datasource.transaction.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.asura.multi.datasource.transaction.dao.entity.PlatformSalaryItem;
import org.asura.multi.datasource.transaction.dao.mapper.PlatformSalaryItemMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 薪资项服务的纯单元测试：把 {@code baseMapper} 换成 mock，只验证"服务自己做了什么"，
 * 真正落库与回滚由 {@code AsuraMultiDatasourceTransactionIT} 在真库上证。
 *
 * <p>这里最值得钉住的是 {@code create} 的<b>回读</b>：直接返回入参对象也能"看起来成功"，
 * 但 {@code create_time}、{@code version}、{@code is_active} 全是 null，前端会显示成空。
 */
class PlatformSalaryItemServiceTest {

    private PlatformSalaryItemMapper mapper;

    private PlatformSalaryItemService service;

    @BeforeEach
    void setUp() {
        // 单测里没有 MyBatis 启动流程，lambdaQuery() 需要先有 TableInfo 缓存，否则报
        // "can not find lambda cache for this entity"——这一步只是把实体的列映射装上，不连库
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                PlatformSalaryItem.class);
        mapper = mock(PlatformSalaryItemMapper.class);
        service = new PlatformSalaryItemService();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
    }

    @Test
    @DisplayName("create 返回的是回读结果，不是入参对象")
    void createReturnsRowRereadFromDatabase() {
        when(mapper.insert(any(PlatformSalaryItem.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, PlatformSalaryItem.class).setId(7);
            return 1;
        });
        PlatformSalaryItem stored = new PlatformSalaryItem();
        stored.setId(7);
        stored.setItemCode("ITEM_001");
        stored.setItemName("基本工资");
        stored.setIsActive(true);
        stored.setVersion(0);
        stored.setCreateTime(LocalDateTime.of(2026, 1, 1, 0, 0));
        when(mapper.selectById(7)).thenReturn(stored);

        PlatformSalaryItem created = service.create("ITEM_001", "基本工资");

        assertThat(created.getId()).isEqualTo(7);
        assertThat(created.getCreateTime()).isNotNull();
        assertThat(created.getIsActive()).isTrue();
        verify(mapper).insert(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("插入被数据库拒绝时 create 返回 null，不假装成功")
    void createReturnsNullWhenInsertAffectsNothing() {
        when(mapper.insert(any(PlatformSalaryItem.class))).thenReturn(0);

        assertThat(service.create("ITEM_001", "基本工资")).isNull();
        // 插入没成功时主键是 null，回读必然查空；这里断言"确实回读了"，而不是凭空造一个对象返回
        verify(mapper).selectById((java.io.Serializable) null);
    }

    @Test
    @DisplayName("createAndFail 的异常必须冒出去，否则事务不会回滚——原实现就是在这里吞掉的")
    void createAndFailLetsExceptionEscape() {
        when(mapper.insert(any(PlatformSalaryItem.class))).thenReturn(1);

        assertThatThrownBy(() -> service.createAndFail("ITEM_002", "应回滚"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("回滚");
        verify(mapper).insert(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("rename 改的是查出来的那条记录的字段，并走 updateById（乐观锁依赖 version 字段）")
    void renameUpdatesFetchedRowById() {
        PlatformSalaryItem stored = new PlatformSalaryItem();
        stored.setId(3);
        stored.setItemCode("ITEM_003");
        stored.setItemName("旧名称");
        stored.setVersion(2);
        when(mapper.selectOne(any(), eq(true))).thenReturn(stored);
        when(mapper.updateById(any(PlatformSalaryItem.class))).thenReturn(1);

        service.rename("ITEM_003", "新名称");

        ArgumentCaptor<PlatformSalaryItem> captor = ArgumentCaptor.forClass(PlatformSalaryItem.class);
        verify(mapper).updateById(captor.capture());
        assertThat(captor.getValue().getItemName()).isEqualTo("新名称");
        assertThat(captor.getValue().getVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("rename 时乐观锁失败（updateById 返回 false）必须报错，不能静默当成功")
    void renameFailsWhenOptimisticLockRejectsUpdate() {
        PlatformSalaryItem stored = new PlatformSalaryItem();
        stored.setId(3);
        stored.setItemCode("ITEM_003");
        stored.setItemName("旧名称");
        stored.setVersion(5);
        when(mapper.selectOne(any(), eq(true))).thenReturn(stored);
        // @Version 参与 WHERE，版本对不上时 UPDATE 影响 0 行——MyBatis-Plus 不抛异常，只返回 false
        when(mapper.updateById(any(PlatformSalaryItem.class))).thenReturn(0);

        assertThatThrownBy(() -> service.rename("ITEM_003", "新名称"))
                .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class)
                .hasMessageContaining("ITEM_003")
                .hasMessageContaining("version=5");
    }

    @Test
    @DisplayName("rename 超长编码/名称在查库前就拒掉：库列宽是 20/200，超长到 insert 时才炸只会变 500")
    void renameRejectsOverlongFieldsBeforeHittingDatabase() {
        // create 与 rename 各有一份 requireLength 调用，删掉 rename 这两行也照样绿——因为它们不影响正常路径
        assertThatThrownBy(() -> service.rename("X".repeat(21), "新名称"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("itemCode")
                .hasMessageContaining("20");

        assertThatThrownBy(() -> service.rename("ITEM_003", "名".repeat(201)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("itemName")
                .hasMessageContaining("200");

        // 校验没过就不能查库、更不能改
        verify(mapper, never()).updateById(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("rename 一个不存在的编码给出明确异常，而不是 NullPointerException")
    void renameRejectsUnknownItemCode() {
        when(mapper.selectOne(any(), eq(true))).thenReturn(null);

        // 专门的不存在异常：HTTP 层要把它翻成 404，而"参数写错"是 400，两者不能混
        assertThatThrownBy(() -> service.rename("NOPE", "新名称"))
                .isInstanceOf(org.asura.multi.datasource.transaction.exception.ResourceNotFoundException.class)
                .hasMessageContaining("NOPE");
        verify(mapper, never()).updateById(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("renameAndFail 在改完之后抛异常，让 @Transactional 回滚这次更新")
    void renameAndFailLetsExceptionEscapeAfterUpdate() {
        PlatformSalaryItem stored = new PlatformSalaryItem();
        stored.setId(3);
        stored.setItemName("旧名称");
        when(mapper.selectOne(any(), eq(true))).thenReturn(stored);
        doAnswer(invocation -> 1).when(mapper).updateById(any(PlatformSalaryItem.class));

        assertThatThrownBy(() -> service.renameAndFail("ITEM_003", "新名称"))
                .isInstanceOf(IllegalStateException.class);
        verify(mapper).updateById(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("itemCode 超过 varchar(20) 在入库前拒掉，不等 MySQL 报 Data too long")
    void createRejectsTooLongItemCodeBeforeInsert() {
        String tooLong = "Z".repeat(PlatformSalaryItemService.ITEM_CODE_MAX_LENGTH + 1);

        assertThatThrownBy(() -> service.create(tooLong, "名称"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("itemCode")
                .hasMessageContaining("20");
        verify(mapper, never()).insert(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("itemName 超过 varchar(200) 同样在入库前拒掉")
    void createRejectsTooLongItemNameBeforeInsert() {
        String tooLong = "名".repeat(PlatformSalaryItemService.ITEM_NAME_MAX_LENGTH + 1);

        assertThatThrownBy(() -> service.create("ITEM_OK", tooLong))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("itemName");
        verify(mapper, never()).insert(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("itemCode 为空直接拒，不落一条 item_code='' 的脏数据")
    void createRejectsBlankItemCode() {
        assertThatThrownBy(() -> service.create("  ", "名称"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("itemCode 不能为空");
        verify(mapper, never()).insert(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("itemName 允许为空（数据库列可空），不能因为名称没填就拒掉")
    void createAllowsBlankItemName() {
        when(mapper.insert(any(PlatformSalaryItem.class))).thenReturn(1);
        when(mapper.selectById(any())).thenReturn(new PlatformSalaryItem());

        service.create("ITEM_NONAME", null);

        verify(mapper).insert(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("正好等于列宽要通过，差一个字符才拒")
    void createAcceptsValueExactlyAtColumnWidth() {
        String exactly20 = "Z".repeat(PlatformSalaryItemService.ITEM_CODE_MAX_LENGTH);
        when(mapper.insert(any(PlatformSalaryItem.class))).thenReturn(1);
        when(mapper.selectById(any())).thenReturn(new PlatformSalaryItem());

        service.create(exactly20, "名称");

        verify(mapper).insert(any(PlatformSalaryItem.class));
    }

    @Test
    @DisplayName("getByItemCode 把编码放进查询条件，查不到返回 null")
    void getByItemCodeFiltersByCode() {
        when(mapper.selectOne(any(), eq(true))).thenReturn(null);

        assertThat(service.getByItemCode("ITEM_009")).isNull();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<PlatformSalaryItem>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectOne(captor.capture(), eq(true));
        assertThat(captor.getValue().getSqlSegment()).contains("item_code");
    }

    @Test
    @DisplayName("create 落库前 trim 编码与名称：唯一索引眼里 \" SA-1 \" 和 \"SA-1\" 是两个值")
    void createTrimsCodeAndNameBeforeInsert() {
        when(mapper.insert(any(PlatformSalaryItem.class))).thenReturn(1);
        when(mapper.selectById(any())).thenReturn(new PlatformSalaryItem());

        service.create("  SA-1  ", "  基本工资  ");

        ArgumentCaptor<PlatformSalaryItem> captor = ArgumentCaptor.forClass(PlatformSalaryItem.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getItemCode()).isEqualTo("SA-1");
        assertThat(captor.getValue().getItemName()).isEqualTo("基本工资");
    }

    @Test
    @DisplayName("先 trim 再判长度：\" + 20 个字符 + \" 是 22 个 char，但落库只有 20 个")
    void createTrimsBeforeLengthCheck() {
        String padded = " " + "Z".repeat(PlatformSalaryItemService.ITEM_CODE_MAX_LENGTH) + " ";
        when(mapper.insert(any(PlatformSalaryItem.class))).thenReturn(1);
        when(mapper.selectById(any())).thenReturn(new PlatformSalaryItem());

        service.create(padded, "名称");

        verify(mapper).insert(any(PlatformSalaryItem.class));
    }
}
