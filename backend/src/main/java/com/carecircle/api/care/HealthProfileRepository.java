package com.carecircle.api.care;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HealthProfileRepository extends JpaRepository<HealthProfile, UUID> {}
