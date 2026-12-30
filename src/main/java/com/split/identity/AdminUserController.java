package com.split.identity;

import com.split.identity.AdminDtos.LimitsRequest;
import com.split.identity.AdminDtos.AdminDeleteRequest;
import com.split.identity.AdminDtos.AdminUserPage;
import com.split.identity.AdminDtos.AuditPage;
import com.split.identity.AdminDtos.BanEntry;
import com.split.identity.AdminDtos.BanRequest;
import com.split.identity.AdminDtos.SuspendRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin only (the rule for /api/v1/admin/** is in SecurityConfig). The accounts list, the actions, bans and the audit log. */
@RestController
@RequestMapping("/api/v1/admin")
class AdminUserController {

    private final AdminUserService service;

    AdminUserController(AdminUserService service) {
        this.service = service;
    }

    @GetMapping("/users")
    AdminUserPage users(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.list(q, page, size);
    }

    @PostMapping("/users/{id}/password-reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void passwordReset(@AuthenticationPrincipal AuthUser admin, @PathVariable long id) {
        service.sendPasswordReset(admin.id(), id);
    }

    @PostMapping("/users/{id}/verification-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verification(@AuthenticationPrincipal AuthUser admin, @PathVariable long id) {
        service.sendVerification(admin.id(), id);
    }

    @PostMapping("/users/{id}/suspend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void suspend(@AuthenticationPrincipal AuthUser admin, @PathVariable long id,
            @Valid @RequestBody SuspendRequest request) {
        service.suspend(admin.id(), id, request.days(), request.reason());
    }

    @PostMapping("/users/{id}/limits")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void limits(@AuthenticationPrincipal AuthUser admin, @PathVariable long id,
            @Valid @RequestBody LimitsRequest request) {
        service.setLimits(admin.id(), id, request.maxClips(), request.maxStorageMb(), request.dailySplits(),
                request.dailyChars(),
                request.dailyMelodies());
    }

    @PostMapping("/users/{id}/unsuspend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unsuspend(@AuthenticationPrincipal AuthUser admin, @PathVariable long id) {
        service.unsuspend(admin.id(), id);
    }

    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal AuthUser admin, @PathVariable long id,
            @Valid @RequestBody AdminDeleteRequest request) {
        service.delete(admin.id(), id, request.confirmEmail(), request.reason());
    }

    @GetMapping("/bans")
    List<BanEntry> bans() {
        return service.bans();
    }

    @PostMapping("/bans")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void ban(@AuthenticationPrincipal AuthUser admin, @Valid @RequestBody BanRequest request) {
        service.ban(admin.id(), request.email(), request.reason());
    }

    @PostMapping("/bans/{id}/remove")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unban(@AuthenticationPrincipal AuthUser admin, @PathVariable long id) {
        service.unban(admin.id(), id);
    }

    @GetMapping("/audit")
    AuditPage audit(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "30") int size) {
        return service.audit(page, size);
    }
}
