package com.carecircle.api.calls;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface CallScheduleRepository extends JpaRepository<CallSchedule, UUID> {
    @Query("select s from CallSchedule s where s.elderlyProfileId = ?1 order by s.localTime")
    List<CallSchedule> findForSenior(UUID seniorId);
}

interface WellnessCheckinRepository extends JpaRepository<WellnessCheckin, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from WellnessCheckin c where c.id = ?1")
    Optional<WellnessCheckin> findForUpdate(UUID id);

    @Query("select c from WellnessCheckin c where c.elderlyProfileId = ?1 and c.scheduledFor >= ?2 order by c.scheduledFor desc")
    List<WellnessCheckin> findForSeniorSince(UUID seniorId, Instant since);

    @Query("select c from WellnessCheckin c where c.needsAttention = true and c.attentionResolvedAt is null order by c.stateChangedAt")
    List<WellnessCheckin> findNeedingAttention();
}

interface CallAttemptRepository extends JpaRepository<CallAttempt, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CallAttempt a where a.id = ?1")
    Optional<CallAttempt> findForUpdate(UUID id);

    @Query("select a from CallAttempt a where a.provider = ?1 and a.providerCallId = ?2")
    Optional<CallAttempt> findByProviderCall(String provider, String providerCallId);

    @Query("select a from CallAttempt a where a.checkinId = ?1 order by a.attemptNumber")
    List<CallAttempt> findForCheckin(UUID checkinId);

    @Query("select a from CallAttempt a where a.provider = ?1 and a.requestedAt is not null and a.endedAt is null order by a.requestedAt")
    List<CallAttempt> findOpen(String provider);
}

interface CallSessionRepository extends JpaRepository<CallSession, UUID> {
    @Query("select s from CallSession s where s.callAttemptId = ?1")
    Optional<CallSession> findByAttempt(UUID attemptId);
}
