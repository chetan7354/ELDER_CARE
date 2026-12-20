package com.carecircle.api.identity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {
    @Id
    private UUID id;
    private UUID userId;
    private String tokenHash;
    private UUID familyId;
    private Instant expiresAt;
    private Instant revokedAt;
    private UUID replacedBy;
    private String createdIp;
    private String userAgent;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();

    protected RefreshToken() {}

    public RefreshToken(UUID userId, String tokenHash, UUID familyId, Instant expiresAt, String ip, String ua) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.expiresAt = expiresAt;
        this.createdIp = ip;
        this.userAgent = ua;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public boolean isUsable(Instant now) { return revokedAt == null && expiresAt.isAfter(now); }
    public void revoke(Instant now, UUID replacedBy) {
        if (revokedAt == null) {
            this.revokedAt = now;
            this.replacedBy = replacedBy;
        }
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getFamilyId() { return familyId; }
    public Instant getRevokedAt() { return revokedAt; }
    /** Set only when this token was rotated, i.e. a newer token was issued in its place. */
    public UUID getReplacedBy() { return replacedBy; }
}
