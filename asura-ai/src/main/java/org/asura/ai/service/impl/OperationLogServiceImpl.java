package org.asura.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.ai.dto.PageResponse;
import org.asura.ai.entity.OperationLog;
import org.asura.ai.mapper.OperationLogMapper;
import org.asura.ai.service.OperationLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class OperationLogServiceImpl implements OperationLogService {

    @Autowired
    private OperationLogMapper operationLogMapper;

    @Override
    public void log(String userId, String username, String operation, String targetType, String targetId, String ipAddress) {
        OperationLog log = new OperationLog();
        log.setUserId(userId);
        log.setUsername(username);
        log.setOperation(operation);
        log.setTargetType(targetType);
        log.setTargetId(targetId);
        log.setIpAddress(ipAddress);
        log.setTimestamp(LocalDateTime.now());
        operationLogMapper.insert(log);
    }

    @Override
    public List<OperationLog> getLogsByUserId(String userId) {
        return operationLogMapper.selectByUserId(userId);
    }

    @Override
    public List<OperationLog> getLogsByOperation(String operation) {
        return operationLogMapper.selectByOperation(operation);
    }

    @Override
    public List<OperationLog> getAllLogs(int page, int size) {
        PageResponse.requireValidPage(page, size);
        // +1 不是笔误：接口的 page 从 0 开始（和 /api/documents 一致），
        // 而 MyBatis-Plus 的 Page.current 从 1 开始。原来直接传 page，
        // 于是 page=1 算出来的 offset 还是 0 —— 第 1 页和第 0 页返回同一批数据，
        // 前端翻页到第二页看起来"卡住了"。
        Page<OperationLog> pageRequest = new Page<>((long) page + 1, size);
        LambdaQueryWrapper<OperationLog> query = new LambdaQueryWrapper<>();
        query.orderByDesc(OperationLog::getTimestamp);
        IPage<OperationLog> result = operationLogMapper.selectPage(pageRequest, query);
        return result.getRecords();
    }
}
