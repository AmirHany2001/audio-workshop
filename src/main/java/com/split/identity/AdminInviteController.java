package com.split.identity;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin only: the rule for /api/v1/admin/** is in SecurityConfig (hasRole ADMIN), so it cannot be forgotten here. */
@RestController
@RequestMapping("/api/v1/admin")
class AdminInviteController {

    private final InviteCodeAdminService service;

    AdminInviteController(InviteCodeAdminService service) {
        this.service = service;
    }

    @PostMapping("/invite-codes")
    @ResponseStatus(HttpStatus.CREATED)
    CreatedInviteCode create(@AuthenticationPrincipal AuthUser admin,
            @Valid @RequestBody(required = false) CreateInviteCodeRequest request) {
        return service.create(admin.id(), request);
    }

    @org.springframework.web.bind.annotation.GetMapping("/invite-codes")
    java.util.List<AdminDtos.InviteEntry> list() {
        return service.list();
    }

    @org.springframework.web.bind.annotation.PostMapping("/invite-codes/{id}/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@AuthenticationPrincipal AuthUser admin, @org.springframework.web.bind.annotation.PathVariable long id) {
        service.revoke(admin.id(), id);
    }
}
