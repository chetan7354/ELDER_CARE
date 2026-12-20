package com.carecircle.api.care;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface FamilyRelationshipRepository extends JpaRepository<FamilyRelationship, UUID> {
    @Query("select r from FamilyRelationship r where r.elderlyProfileId = ?1 and r.userId = ?2 and r.status = 'ACTIVE'")
    Optional<FamilyRelationship> findActive(UUID seniorId, UUID userId);

    @Query("select r from FamilyRelationship r where r.elderlyProfileId = ?1 and r.status = 'ACTIVE' order by r.alertPriority, r.createdAt")
    List<FamilyRelationship> findActiveForSenior(UUID seniorId);
}
