package org.asura.mybatisplus.druid.dynamic.datasource.web;

import jakarta.validation.Valid;
import org.asura.mybatisplus.druid.dynamic.datasource.service.TenantAdminService;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.RegisterTenantCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.web.dto.RegisterTenantRequest;
import org.asura.mybatisplus.druid.dynamic.datasource.web.dto.TenantResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tenants")
public class TenantAdminController {

    private final TenantAdminService tenantAdminService;

    public TenantAdminController(TenantAdminService tenantAdminService) {
        this.tenantAdminService = tenantAdminService;
    }

    @GetMapping
    public List<TenantResponse> list() {
        return tenantAdminService.list().stream().map(TenantResponse::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TenantResponse register(@Valid @RequestBody RegisterTenantRequest request) {
        return TenantResponse.from(tenantAdminService.register(
                new RegisterTenantCommand(request.key(), request.displayName())));
    }

    @DeleteMapping("/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable String key) {
        tenantAdminService.remove(key);
    }
}
