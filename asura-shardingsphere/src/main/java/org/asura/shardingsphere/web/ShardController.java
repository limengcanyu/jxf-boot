package org.asura.shardingsphere.web;

import org.asura.shardingsphere.service.ShardInfoService;
import org.asura.shardingsphere.web.dto.ShardInfoResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 巡检接口：看当前跑的是哪套规格、数据落在哪些物理表里。
 */
@RestController
@RequestMapping("/api/shards")
public class ShardController {

    private final ShardInfoService shardInfoService;

    public ShardController(ShardInfoService shardInfoService) {
        this.shardInfoService = shardInfoService;
    }

    @GetMapping("/info")
    public ShardInfoResponse info() {
        return new ShardInfoResponse(
                shardInfoService.ruleSet(),
                shardInfoService.dataSources(),
                shardInfoService.distribution().stream()
                        .map(stat -> new ShardInfoResponse.ShardTableRow(stat.dataSource(), stat.table(), stat.rows()))
                        .toList());
    }
}
