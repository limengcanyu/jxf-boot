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
    @DisplayName("空表返回空列表，不抛异常")
    void emptyTreeIsEmptyList() {
        when(categoryMapper.selectList(isNull())).thenReturn(new ArrayList<>());

        assertThat(service.getCategoryTree()).isEmpty();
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
        assertThat(captor.getValue().getUpdatedAt()).isNotNull();
        assertThat(updated.getId()).isEqualTo("c-1");

        when(categoryMapper.selectById("missing")).thenReturn(null);
        assertThat(service.updateCategory("missing", patch)).isNull();
        // 全程只有"存在的那次"落库，不存在的分支不能写
        verify(categoryMapper, times(1)).updateById(any(DocumentCategory.class));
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
