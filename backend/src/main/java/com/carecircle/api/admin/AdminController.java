package com.carecircle.api.admin;

import com.carecircle.api.admin.AdminDtos.*;
import com.carecircle.api.audit.AuditLogView;
import com.carecircle.api.audit.AuditQueryService;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.AuthDtos.MeResponse;
import com.carecircle.api.identity.CurrentUserService;
import com.carecircle.api.identity.Role;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private final AdminService admin;
    private final AuditQueryService auditQuery;
    private final CurrentUserService current;

    public AdminController(AdminService admin, AuditQueryService auditQuery, CurrentUserService current) {
        this.admin = admin;
        this.auditQuery = auditQuery;
        this.current = current;
    }

    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    public MeResponse createStaff(@Valid @RequestBody CreateStaffRequest req) {
        return admin.createStaff(current.require(), req);
    }

    @PatchMapping("/users/{id}/status")
    public MeResponse status(@PathVariable UUID id, @Valid @RequestBody UpdateUserStatusRequest req) {
        return admin.setStatus(current.require(), id, req.status(), req.reason());
    }

    @PutMapping("/users/{id}/permissions")
    public MeResponse permissions(@PathVariable UUID id, @Valid @RequestBody UpdatePermissionsRequest req) {
        return admin.setPermissions(current.require(), id, req.permissions());
    }

    /** Audit log is admin-only. */
    @GetMapping("/audit-logs")
    public List<AuditLogView> audit(@RequestParam(required = false) UUID seniorId,
                                    @RequestParam(defaultValue = "100") int limit) {
        if (current.require().getRole() != Role.ADMIN) throw ApiException.forbidden("Administrator only");
        return seniorId == null ? auditQuery.recent(limit) : auditQuery.forSenior(seniorId, limit);
    }
}
