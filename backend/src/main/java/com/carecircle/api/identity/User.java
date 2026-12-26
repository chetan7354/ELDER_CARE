package com.carecircle.api.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "users")
public class User {
    @Id
    private UUID id;
    private String email;
    @Column(name = "phone_e164")
    private String phoneE164;
    private String passwordHash;
    private String fullName;
    @Enumerated(EnumType.STRING)
    private Role role;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "staff_permissions", columnDefinition = "text[]")
    private String[] staffPermissions = new String[0];
    private String status = "ACTIVE";
    private String preferredLanguage = "en";
    private int failedLoginCount;
    private Instant lockedUntil;
    private Instant lastLoginAt;
    private Instant deletedAt;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    @Version
    private long version;

    protected User() {}

    public User(String email, String phoneE164, String passwordHash, String fullName, Role role) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.phoneE164 = phoneE164;
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.role = role;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public boolean isActive() { return "ACTIVE".equals(status) && deletedAt == null; }
    public boolean isDeleted() { return deletedAt != null; }
    public boolean isLocked(Instant now) { return lockedUntil != null && lockedUntil.isAfter(now); }

    public void recordFailedLogin(Instant now, int maxAttempts, long lockMinutes) {
        failedLoginCount++;
        if (failedLoginCount >= maxAttempts) {
            lockedUntil = now.plusSeconds(lockMinutes * 60);
            failedLoginCount = 0;
        }
    }

    /** Operator recovery: new password and lockout cleared. Caller revokes sessions and audits. */
    public void resetPassword(String newHash) {
        this.passwordHash = newHash;
        this.failedLoginCount = 0;
        this.lockedUntil = null;
    }

    public void recordSuccessfulLogin(Instant now) {
        failedLoginCount = 0;
        lockedUntil = null;
        lastLoginAt = now;
    }

    public Set<StaffPermission> permissions() {
        return Arrays.stream(staffPermissions == null ? new String[0] : staffPermissions)
                .map(StaffPermission::valueOf).collect(Collectors.toUnmodifiableSet());
    }

    public void setPermissions(Set<StaffPermission> perms) {
        this.staffPermissions = perms.stream().map(Enum::name).sorted().toArray(String[]::new);
    }

    public boolean hasPermission(StaffPermission p) { return role.isStaff() && permissions().contains(p); }

    public UUID getId() { return id; }
    public String getEmail() { return email; }
    public String getPhoneE164() { return phoneE164; }
    public String getPasswordHash() { return passwordHash; }
    public String getFullName() { return fullName; }
    public Role getRole() { return role; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPreferredLanguage() { return preferredLanguage; }
    public void setPreferredLanguage(String l) { this.preferredLanguage = l; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public Instant getCreatedAt() { return createdAt; }
}
