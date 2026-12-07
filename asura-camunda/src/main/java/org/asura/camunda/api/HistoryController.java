package org.asura.camunda.api;

import org.asura.camunda.api.dto.ActivityView;
import org.asura.camunda.api.dto.HistoricTaskView;
import org.asura.camunda.api.dto.ApiResponse;
import org.asura.camunda.process.HistoryQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/history")
public class HistoryController {

    private final HistoryQueryService historyQueryService;

    public HistoryController(HistoryQueryService historyQueryService) {
        this.historyQueryService = historyQueryService;
    }

    @GetMapping("/instances/{id}/activities")
    public ApiResponse<List<ActivityView>> activities(@PathVariable String id) {
        return ApiResponse.ok(historyQueryService.activities(id));
    }

    @GetMapping("/instances/{id}/tasks")
    public ApiResponse<List<HistoricTaskView>> tasks(@PathVariable String id) {
        return ApiResponse.ok(historyQueryService.tasks(id));
    }

    /** 平均办结时长，报表/看板用 */
    @GetMapping("/statistics/duration")
    public ApiResponse<Map<String, Object>> duration(
            @RequestParam String definitionKey,
            @RequestParam(defaultValue = "200") int sampleSize) {
        int sample = Math.min(Math.max(sampleSize, 1), 1000);
        return ApiResponse.ok(Map.of(
                "definitionKey", definitionKey,
                "sampleSize", sample,
                "averageSeconds", historyQueryService.averageDurationSeconds(definitionKey, sample)));
    }
}
