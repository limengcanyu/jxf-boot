package org.asura.camunda.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, Long> {

    Optional<LeaveRequest> findByBusinessKey(String businessKey);

    Optional<LeaveRequest> findByProcessInstanceId(String processInstanceId);
}
