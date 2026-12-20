package com.carecircle.api.care;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EmergencyContactRepository extends JpaRepository<EmergencyContact, UUID> {
    @Query("select c from EmergencyContact c where c.elderlyProfileId = ?1 and c.deletedAt is null order by c.priority, c.createdAt")
    List<EmergencyContact> findLiveForSenior(UUID seniorId);

    @Query("select c from EmergencyContact c where c.id = ?2 and c.elderlyProfileId = ?1 and c.deletedAt is null")
    Optional<EmergencyContact> findLive(UUID seniorId, UUID id);
}
