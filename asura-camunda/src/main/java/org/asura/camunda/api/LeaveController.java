package org.asura.camunda.api;

import jakarta.validation.Valid;
import org.asura.camunda.api.dto.LeaveSubmitRequest;
import org.asura.camunda.api.dto.LeaveView;
import org.asura.camunda.api.dto.ApiResponse;
import org.asura.camunda.domain.LeaveRequest;
import org.asura.camunda.domain.LeaveRequestService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 业务入口示例：提交请假单同时启动流程。
 * 调用方不用关心流程引擎，只看到一个"提交"接口。
 */
@RestController
@RequestMapping("/api/leave")
public class LeaveController {

    private final LeaveRequestService leaveRequestService;

    public LeaveController(LeaveRequestService leaveRequestService) {
        this.leaveRequestService = leaveRequestService;
    }

    @PostMapping
    public ApiResponse<LeaveRequestService.SubmitResult> submit(@Valid @RequestBody LeaveSubmitRequest request) {
        return ApiResponse.ok(leaveRequestService.submit(new LeaveRequestService.SubmitCommand(
                request.businessKey(), request.applicant(), request.leaveDays(), request.reason())));
    }

    @GetMapping("/{businessKey}")
    public ApiResponse<LeaveView> get(@PathVariable String businessKey) {
        LeaveRequest request = leaveRequestService.getByBusinessKey(businessKey);
        return ApiResponse.ok(new LeaveView(request.getId(), request.getBusinessKey(), request.getApplicant(),
                request.getLeaveDays(), request.getReason(), request.getStatus(), request.getProcessInstanceId(),
                request.getCreatedAt(), request.getUpdatedAt()));
    }
}
