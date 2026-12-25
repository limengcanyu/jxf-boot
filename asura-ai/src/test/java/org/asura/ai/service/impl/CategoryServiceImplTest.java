package org.asura.ai.service.impl;

import org.asura.ai.entity.DocumentCategory;
import org.asura.ai.mapper.DocumentCategoryMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 分类服务，重点是"树"。
 *
 * <p>接口叫 {@code /api/categories/tree}，返回类型是 {@code List<DocumentCategory>}，
 * 而实体没有 children 字段——原来的实现只把根节点挑出来、对子节点排了序，
 * 排完的列表挂在局部变量上就丢了，前端拿到的是一层扁平列表，子分类全部消失。
 * 下面两条用例钉住"子节点必须挂在父节点上"和"同级按 sortOrder 升序、null 排最后"。
 */
class CategoryServiceImplTest {

    private final DocumentCategoryMapper categoryMapper = mock(DocumentCategoryMapper.class);
    private final CategoryServiceImpl service = new CategoryServiceImpl();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "categoryMapper", categoryMapper);
    }

    @Test
    @DisplayName("创建分类时两个时间戳都填上")
    void createCategoryStampsTimestamps() {
        DocumentCategory input = category("c-1", "合同", null, 1);

        DocumentCategory saved = service.createCategory(input);

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        verify(categoryMapper).insert(input);
    }

    @Test
    @DisplayName("树接口的两层结构：子节点挂在父节点上")
    void categoryTreeNestsChildren() {
        when(categoryMapper.selectList(isNull())).thenReturn(List.of(
                category("root", "法务", null, 1),
                category("child-1", "合同", "root", 2),
                category("child-2", "诉讼", "root", 1)));

        List<DocumentCategory> tree = service.getCategoryTree();

        assertThat(tree).extracting(DocumentCategory::getId).containsExactly("root");
        DocumentCategory root = tree.get(0);
        assertThat(root.getChildren())
                .as("接口叫 tree，子分类必须挂在父节点的 children 上")
                .isNotNull()
                .extracting(DocumentCategory::getId)
                .containsExactly("child-2", "child-1");
    }

    @Test
    @DisplayName("同级按 sortOrder 升序，null 排最后")
    void childrenSortedWithNullLast() {
        DocumentCategory a = category("a", "A", "root", 3);
        DocumentCategory b = category("b", "B", "root", null);
        DocumentCategory c = category("c", "C", "root", 1);
        when(categoryMapper.selectList(isNull())).thenReturn(List.of(
                category("root", "根", null, 1), a, b, c));

        List<DocumentCategory> children = service.getCategoryTree().get(0).getChildren();

        assertThat(children).extracting(DocumentCategory::getId).containsExactly("c", "a", "b");
    }

    @Test
    @DisplayName("40 个兄弟的排序：带 sortOrder 的按值升序在前、未填的保持原顺序垫底")
    void manySiblingsAreFullySorted() {
        // 元素多到 TimSort 走归并：只测 2~3 个兄弟时，比较器里
        // "两边都没填返回 0"、"左边没填返回 1" 这两句写反了也看不出区别
        List<DocumentCategory> all = new ArrayList<>();
        all.add(category("root", "根", null, 0));
        for (int i = 0; i < 40; i++) {
            String id = "c" + (i < 10 ? "0" + i : String.valueOf(i));
            all.add(category(id, id, "root", i % 2 == 0 ? null : 40 - i));
        }
        when(categoryMapper.selectList(isNull())).thenReturn(all);

        List<String> sorted = service.getCategoryTree().get(0).getChildren().stream()
                .map(DocumentCategory::getId).toList();

        List<String> expected = new ArrayList<>();
        // 值 = 40 - i，i 为奇数：c39(值 1) 排最前，c01(值 39) 排最后
        for (int i = 39; i > 0; i -= 2) {
            expected.add("c" + (i < 10 ? "0" + i : String.valueOf(i)));
        }
        // 未填的 i 为偶数，稳定排序保持原顺序
        for (int i = 0; i < 40; i += 2) {
            expected.add("c" + (i < 10 ? "0" + i : String.valueOf(i)));
        }
        assertThat(sorted).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("空表返回空列表，不抛异常")
    void emptyTreeIsEmptyList() {
        when(categoryMapper.selectList(isNull())).thenReturn(new ArrayList<>());

        assertThat(service.getCategoryTree()).isEmpty();
    }

    @Test
    @DisplayName("三层树：孙子节点也要挂在父节点上（递归少一层就只剩两层）")
    void categoryTreeNestsGrandChildren() {
        when(categoryMapper.selectList(isNull())).thenReturn(List.of(
                category("root", "法务", null, 1),
                category("child", "合同", "root", 1),
                category("grand", "采购合同", "child", 1),
                category("grand-2", "销售合同", "child", 2)));

        List<DocumentCategory> tree = service.getCategoryTree();

        assertThat(tree).extracting(DocumentCategory::getId).containsExactly("root");
        DocumentCategory child = tree.get(0).getChildren().get(0);
        assertThat(child.getId()).isEqualTo("child");
        assertThat(child.getChildren())
                .as("只递归一层时孙分类就在返回里彻底消失")
                .extracting(DocumentCategory::getId)
                .containsExactly("grand", "grand-2");
    }

    @Test
    @DisplayName("根节点之间也按 sortOrder 排：不排就按 mapper 返回顺序给前端")
    void rootCategoriesAreSorted() {
        when(categoryMapper.selectList(isNull())).thenReturn(List.of(
                category("root-3", "C", null, 3),
                category("root-null", "D", null, null),
                category("root-1", "A", null, 1),
                category("root-2", "B", "", 2)));

        assertThat(service.getCategoryTree())
                .extracting(DocumentCategory::getId)
                .containsExactly("root-1", "root-2", "root-3", "root-null");
    }

    @Test
    @DisplayName("更新存在的分类会覆盖四个可改字段；不存在则返回 null 且不落库")
    void updateCategoryOnlyWhenExists() {
        DocumentCategory existing = category("c-1", "旧名", null, 1);
        when(categoryMapper.selectById("c-1")).thenReturn(existing);

        DocumentCategory patch = category(null, "新名", "parent-9", 7);
        patch.setDescription("新描述");
        DocumentCategory updated = service.updateCategory("c-1", patch);

        ArgumentCaptor<DocumentCategory> captor = ArgumentCaptor.forClass(DocumentCategory.class);
        verify(categoryMapper).updateById(captor.capture());
        assertThat(captor.getValue().getName()).isEqualTo("新名");
        assertThat(captor.getValue().getParentId()).isEqualTo("parent-9");
        assertThat(captor.getValue().getSortOrder()).isEqualTo(7);
        assertThat(captor.getValue().getDescription())
                .as("描述漏掉赋值，前端改了就白改，回读还是旧描述")
                .isEqualTo("新描述");
        assertThat(captor.getValue().getUpdatedAt()).isNotNull();
        assertThat(updated.getId()).isEqualTo("c-1");

        when(categoryMapper.selectById("missing")).thenReturn(null);
        assertThat(service.updateCategory("missing", patch)).isNull();
        // 全程只有"存在的那次"落库，不存在的分支不能写
        verify(categoryMapper, times(1)).updateById(any(DocumentCategory.class));
    }

    @Test
    @DisplayName("不能把分类挂到自己下面：一挂就再也不会出现在树里")
    void rejectsSelfParent() {
        when(categoryMapper.selectById("c-1")).thenReturn(category("c-1", "合同", null, 1));

        assertThatThrownBy(() -> service.updateCategory("c-1", category(null, "合同", "c-1", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分类不能挂到自己下面");
        verify(categoryMapper, never()).updateById(any(DocumentCategory.class));
    }

    @Test
    @DisplayName("不能挂到自己的子分类下面：A→B→A 之后两个分类都成了孤儿")
    void rejectsParentThatIsOwnDescendant() {
        when(categoryMapper.selectById("c-1")).thenReturn(category("c-1", "法务", null, 1));
        when(categoryMapper.selectById("c-2")).thenReturn(category("c-2", "合同", "c-1", 2));

        assertThatThrownBy(() -> service.updateCategory("c-1", category(null, "法务", "c-2", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("会形成环");
        verify(categoryMapper, never()).updateById(any(DocumentCategory.class));
    }

    @Test
    @DisplayName("创建时自己带 id 又把自己当父节点，同样要拒")
    void rejectsSelfParentOnCreate() {
        DocumentCategory input = category("c-9", "合同", "c-9", 1);

        assertThatThrownBy(() -> service.createCategory(input))
                .hasMessageContaining("分类不能挂到自己下面");
        verify(categoryMapper, never()).insert(any(DocumentCategory.class));
    }

    @Test
    @DisplayName("parentId 为空串和 null 都算根节点")
    void emptyParentIdCountsAsRoot() {
        when(categoryMapper.selectList(isNull())).thenReturn(List.of(
                category("root-null", "A", null, 1),
                category("root-empty", "B", "", 2)));

        assertThat(service.getCategoryTree())
                .extracting(DocumentCategory::getId)
                .containsExactly("root-null", "root-empty");
    }

    @Test
    @DisplayName("两个兄弟都没填 sortOrder 时保持原顺序，不炸")
    void bothNullSortOrdersAreEqual() {
        when(categoryMapper.selectList(isNull())).thenReturn(List.of(
                category("root", "根", null, 1),
                category("a", "A", "root", null),
                category("b", "B", "root", null)));

        assertThat(service.getCategoryTree().get(0).getChildren())
                .extracting(DocumentCategory::getId)
                .containsExactly("a", "b");
    }

    @Test
    @DisplayName("创建时不带 id 也不带父节点：不做任何环校验，直接落库")
    void createWithoutIdOrParentSkipsCycleCheck() {
        DocumentCategory input = category(null, "新分类", null, 1);

        assertThat(service.createCategory(input)).isSameAs(input);
        verify(categoryMapper).insert(input);
        verify(categoryMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("祖先链以空串结尾时循环正常结束，不无限转")
    void ancestorChainEndsAtEmptyParent() {
        when(categoryMapper.selectById("c-1")).thenReturn(category("c-1", "合同", null, 1));
        when(categoryMapper.selectById("p-1")).thenReturn(category("p-1", "法务", "", 1));

        DocumentCategory patch = category(null, "合同", "p-1", 1);
        assertThat(service.updateCategory("c-1", patch)).isNotNull();
        verify(categoryMapper).updateById(any(DocumentCategory.class));
    }

    @Test
    @DisplayName("空串 id / 空串 parentId 都按\"没填\"处理，不做环校验")
    void emptyStringsSkipCycleCheck() {
        DocumentCategory created = service.createCategory(category("", "顶层", "", 1));
        assertThat(created.getId()).isEmpty();
        verify(categoryMapper, never()).selectById(any());

        // 更新时 parentId 传空串：等价于"移到顶层"，祖先链根本不去走
        when(categoryMapper.selectById("c-2")).thenReturn(category("c-2", "合同", "p-1", 1));
        DocumentCategory updated = service.updateCategory("c-2", category(null, "合同", "", 1));

        assertThat(updated.getParentId()).isEmpty();
        verify(categoryMapper).updateById(any(DocumentCategory.class));
    }

    @Test
    @DisplayName("更新时不填父节点（parentId 为 null）：直接当成移到顶层，不做环校验")
    void updateWithoutParentSkipsCycleCheck() {
        when(categoryMapper.selectById("c-1")).thenReturn(category("c-1", "合同", "p-1", 1));

        DocumentCategory patch = category(null, "合同", null, 9);
        DocumentCategory updated = service.updateCategory("c-1", patch);

        assertThat(updated.getParentId()).isNull();
        verify(categoryMapper).updateById(any(DocumentCategory.class));
    }

    @Test
    @DisplayName("祖先链自己已经成环时靠 visited 兜住，不会转不出来")
    void ancestorChainWithExistingCycleTerminates() {
        // p-1 和 p-2 互为父子（历史脏数据），目标 c-1 挂在 p-1 下
        when(categoryMapper.selectById("p-1")).thenReturn(category("p-1", "法务", "p-2", 1));
        when(categoryMapper.selectById("p-2")).thenReturn(category("p-2", "风控", "p-1", 1));
        when(categoryMapper.selectById("c-1")).thenReturn(category("c-1", "合同", null, 1));

        DocumentCategory patch = category(null, "合同", "p-1", 1);
        assertThat(service.updateCategory("c-1", patch)).isNotNull();
        verify(categoryMapper).updateById(any(DocumentCategory.class));
    }

    @Test
    @DisplayName("删除走 mapper，不先查再删")
    void deleteDelegatesToMapper() {
        service.deleteCategory("c-1");

        verify(categoryMapper).deleteById("c-1");
        verify(categoryMapper, never()).selectById(any());
    }

    private static DocumentCategory category(String id, String name, String parentId, Integer sortOrder) {
        DocumentCategory c = new DocumentCategory();
        c.setId(id);
        c.setName(name);
        c.setParentId(parentId);
        c.setSortOrder(sortOrder);
        return c;
    }

    @Test
    @DisplayName("getAllCategories / getCategoryById 直接委托给 mapper")
    void readsDelegateToMapper() {
        DocumentCategory c = category("c-9", "合同", null, 9);
        when(categoryMapper.selectList(isNull())).thenReturn(new ArrayList<>(List.of(c)));
        when(categoryMapper.selectById("c-9")).thenReturn(c);

        assertThat(service.getAllCategories()).containsExactly(c);
        assertThat(service.getCategoryById("c-9")).isSameAs(c);
        assertThat(service.getCategoryById("missing")).isNull();
    }
}
