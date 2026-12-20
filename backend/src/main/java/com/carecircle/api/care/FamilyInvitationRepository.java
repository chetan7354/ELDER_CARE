package com.carecircle.api.care;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface FamilyInvitationRepository extends JpaRepository<FamilyInvitation, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from FamilyInvitation i where i.tokenHash = ?1")
    Optional<FamilyInvitation> findByTokenHashForUpdate(String tokenHash);

    @Query("select i from FamilyInvitation i where i.elderlyProfileId = ?1 order by i.createdAt desc")
    List<FamilyInvitation> findForSenior(UUID seniorId);
}
