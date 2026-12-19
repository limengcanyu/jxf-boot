package org.asura.camunda.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * 请假单业务实体。businessKey 唯一约束是幂等的最后一道防线：
 * 即使两个请求同时进来，数据库也只会保留一条业务单据。
 */
@Entity
@Table(name = "leave_request", uniqueConstraints = @UniqueConstraint(name = "uk_leave_business_key", columnNames = "business_key"))
public class LeaveRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "business_key", nullable = false, length = 64)
    private String businessKey;

    @Column(nullable = false, length = 64)
    private String applicant;

    @Column(name = "leave_days", nullable = false)
    private int leaveDays;

    @Column(length = 512)
    private String reason;

    /** DRAFT / RUNNING / APPROVED / REJECTED */
    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "process_instance_id", length = 64)
    private String processInstanceId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected LeaveRequest() {
        // for JPA
    }

    public LeaveRequest(String businessKey, String applicant, int leaveDays, String reason) {
        this.businessKey = businessKey;
        this.applicant = applicant;
        this.leaveDays = leaveDays;
        this.reason = reason;
        this.status = "DRAFT";
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void markRunning(String processInstanceId) {
        this.processInstanceId = processInstanceId;
        this.status = "RUNNING";
        this.updatedAt = Instant.now();
    }

    public void finish(boolean approved) {
        this.status = approved ? "APPROVED" : "REJECTED";
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getBusinessKey() {
        return businessKey;
    }

    public String getApplicant() {
        return applicant;
    }

    public int getLeaveDays() {
        return leaveDays;
    }

    public String getReason() {
        return reason;
    }

    public String getStatus() {
        return status;
    }

    public String getProcessInstanceId() {
        return processInstanceId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
