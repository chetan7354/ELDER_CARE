package com.carecircle.api.care;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ElderlyProfileRepository extends JpaRepository<ElderlyProfile, UUID> {
    @Query("select p from ElderlyProfile p where p.id = ?1 and p.deletedAt is null")
    Optional<ElderlyProfile> findLive(UUID id);

    @Query("select p from ElderlyProfile p where p.phoneE164 = ?1 and p.deletedAt is null")
    Optional<ElderlyProfile> findLiveByPhone(String phone);

    @Query("""
           select p from ElderlyProfile p, FamilyRelationship r
           where r.elderlyProfileId = p.id and r.userId = ?1 and r.status = 'ACTIVE' and p.deletedAt is null
           order by p.preferredName
           """)
    List<ElderlyProfile> findForFamilyUser(UUID userId);

    @Query("select p from ElderlyProfile p where p.deletedAt is null order by p.createdAt desc limit 200")
    List<ElderlyProfile> findRecentForStaff();
}
