package org.asura.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 文档分类实体类
 * 支持多级分类
 */
@TableName("document_categories")
public class DocumentCategory {

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;

    private String name;

    private String parentId;

    private String description;

    private Integer sortOrder;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    /**
     * 子分类。树形查询时填充，<b>不是数据库列</b>（@TableField(exist = false)）。
     * 没有这个字段时 /api/categories/tree 只能返回根节点——子分类被算出来又丢掉。
     */
    @TableField(exist = false)
    private List<DocumentCategory> children = new ArrayList<>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getParentId() {
        return parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public List<DocumentCategory> getChildren() {
        return children;
    }

    public void setChildren(List<DocumentCategory> children) {
        this.children = children;
    }
}
