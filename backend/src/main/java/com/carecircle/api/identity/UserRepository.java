package com.carecircle.api.identity;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, UUID> {
    @Query("select u from User u where lower(u.email) = lower(?1) and u.deletedAt is null")
    Optional<User> findActiveByEmail(String email);

    @Query("select u from User u where u.phoneE164 = ?1 and u.deletedAt is null")
    Optional<User> findActiveByPhone(String phone);

    boolean existsByRole(Role role);
}
