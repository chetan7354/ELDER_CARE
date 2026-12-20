package com.carecircle.api.consent;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ConsentRecordRepository extends JpaRepository<ConsentRecord, UUID> {
    @Query("select c from ConsentRecord c where c.elderlyProfileId = ?1 order by c.recordedAt desc, c.createdAt desc")
    List<ConsentRecord> history(UUID seniorId);
}
