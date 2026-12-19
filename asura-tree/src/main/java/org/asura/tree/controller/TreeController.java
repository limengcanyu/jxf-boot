package org.asura.tree.controller;

import org.asura.tree.domain.TreeCriteria;
import org.asura.tree.domain.TreeNode;
import org.asura.tree.service.TreeDemoData;
import org.asura.tree.service.TreeQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tree")
public class TreeController {

    private final TreeQueryService queryService;

    public TreeController(TreeQueryService queryService) {
        this.queryService = queryService;
    }

    /** 完整树，供前端一次拉取后本地过滤 */
    @GetMapping("/demo")
    public List<TreeNode> demo() {
        return queryService.query(TreeDemoData.flat(), null);
    }

    /** 服务端过滤，适合数据量大、不能全量下发的场景 */
    @PostMapping("/query")
    public List<TreeNode> query(@RequestBody TreeCriteria criteria) {
        return queryService.query(TreeDemoData.flat(), criteria);
    }
}
