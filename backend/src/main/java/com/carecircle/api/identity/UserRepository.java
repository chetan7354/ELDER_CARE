package com.carecircle.api.identity;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, UUID> {
    @Query("select u from User u where lower(u.email) = lower(?1) and u.deletedAt is null")
    Optional<User> findActiveByEmail(String email);

    @Query("select u from User u where u.phoneE164 = ?1 and u.deletedAt is null")
    Optional<User> findActiveByPhone(String phone);

    boolean existsByRole(Role role);

    /**
     * Counts a failed sign-in in one atomic statement (no read-modify-write, no version bump), so
     * several attempts arriving at once, e.g. queued while the server was waking up, cannot fail
     * each other with an optimistic-lock error. Reaching {@code max} locks the account until
     * {@code lockUntil} and restarts the count.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            update users set
              locked_until = case when failed_login_count + 1 >= :max then :lockUntil else locked_until end,
              failed_login_count = case when failed_login_count + 1 >= :max then 0 else failed_login_count + 1 end
            where id = :id""", nativeQuery = true)
    int recordFailedLogin(UUID id, int max, Instant lockUntil);

    /** Atomic counterpart of {@link #recordFailedLogin} for a successful sign-in. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update users set failed_login_count = 0, locked_until = null, last_login_at = :now where id = :id",
            nativeQuery = true)
    int recordSuccessfulLogin(UUID id, Instant now);
}
