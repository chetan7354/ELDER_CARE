package com.carecircle.api.calls;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "call_schedules")
public class CallSchedule {
    @Id
    private UUID id;
    private UUID elderlyProfileId;
    private String slot;
    private LocalTime localTime;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "smallint[]")
    private Short[] daysOfWeek = {1, 2, 3, 4, 5, 6, 7};
    private boolean enabled = true;
    private UUID createdBy;
    private Instant createdAt = Instant.now();
    private Instant updatedAt = Instant.now();
    @Version
    private long version;

    protected CallSchedule() {}

    public CallSchedule(UUID seniorId, String slot, LocalTime time, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.elderlyProfileId = seniorId;
        this.slot = slot;
        this.localTime = time;
        this.createdBy = createdBy;
    }

    @PreUpdate
    void touch() { updatedAt = Instant.now(); }

    public boolean runsOn(int isoDayOfWeek) {
        for (Short d : daysOfWeek) if (d == isoDayOfWeek) return true;
        return false;
    }

    public UUID getId() { return id; }
    public UUID getElderlyProfileId() { return elderlyProfileId; }
    public String getSlot() { return slot; }
    public LocalTime getLocalTime() { return localTime; }
    public void setLocalTime(LocalTime t) { localTime = t; }
    public Short[] getDaysOfWeek() { return daysOfWeek; }
    public void setDaysOfWeek(Short[] d) { daysOfWeek = d; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean e) { enabled = e; }
    public long getVersion() { return version; }
}
