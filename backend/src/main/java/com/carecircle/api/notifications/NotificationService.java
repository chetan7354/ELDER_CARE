package com.carecircle.api.notifications;

import com.carecircle.api.care.FamilyRelationship;
import com.carecircle.api.care.FamilyRelationshipRepository;
import com.carecircle.api.identity.User;
import com.carecircle.api.identity.UserRepository;
import com.carecircle.api.jobs.JobQueue;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Family notifications. Written in the caller's transaction (outbox): if the incident is saved, its
 * notifications are too. In-app messages are delivered by being stored; emails are sent by a retried job.
 * A notification is only ever marked SENT when it really was handed to a provider.
 */
@Service
public class NotificationService {
    public static final String JOB_EMAIL = "SEND_EMAIL";
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final int EMAIL_MAX_ATTEMPTS = 5;

    private final JdbcClient jdbc;
    private final FamilyRelationshipRepository relationships;
    private final UserRepository users;
    private final JobQueue jobs;
    private final EmailSender email;
    private final Clock clock;

    public NotificationService(JdbcClient jdbc, FamilyRelationshipRepository relationships, UserRepository users, JobQueue jobs,
                               EmailSender email, Clock clock) {
        this.jdbc = jdbc;
        this.relationships = relationships;
        this.users = users;
        this.jobs = jobs;
        this.email = email;
        this.clock = clock;
    }

    public record Message(String kind, String title, String body) {}

    /** Notifies every active family member who receives alerts, in their alert-priority order. Returns how many people. */
    public int notifyFamily(UUID seniorId, UUID incidentId, Message msg) {
        List<FamilyRelationship> rels = relationships.findActiveForSenior(seniorId).stream()
                .filter(FamilyRelationship::receivesAlerts)
                .sorted(Comparator.comparingInt(FamilyRelationship::getAlertPriority))
                .toList();
        Instant now = clock.instant();
        int people = 0;
        for (FamilyRelationship r : rels) {
            User u = users.findById(r.getUserId()).orElse(null);
            if (u == null || !"ACTIVE".equals(u.getStatus())) continue;
            people++;
            insert(u.getId(), seniorId, incidentId, msg, "IN_APP", "SENT", now);
            if (u.getEmail() != null) {
                UUID id = insert(u.getId(), seniorId, incidentId, msg, "EMAIL", "PENDING", null);
                if (id != null) jobs.enqueue(JOB_EMAIL, Map.of("notificationId", id.toString()), now, "email:" + id, EMAIL_MAX_ATTEMPTS);
            }
        }
        return people;
    }

    /** One person (e.g. a responder): in-app now, plus email if they have one. Idempotent per incident and kind. */
    public void notifyUser(UUID userId, UUID seniorId, UUID incidentId, Message msg) {
        User u = users.findById(userId).orElse(null);
        if (u == null || !"ACTIVE".equals(u.getStatus())) return;
        insert(u.getId(), seniorId, incidentId, msg, "IN_APP", "SENT", clock.instant());
        if (u.getEmail() != null) {
            UUID id = insert(u.getId(), seniorId, incidentId, msg, "EMAIL", "PENDING", null);
            if (id != null) jobs.enqueue(JOB_EMAIL, Map.of("notificationId", id.toString()), clock.instant(), "email:" + id, EMAIL_MAX_ATTEMPTS);
        }
    }

    private UUID insert(UUID user, UUID senior, UUID incident, Message m, String channel, String status, Instant sentAt) {
        UUID id = UUID.randomUUID();
        int n = jdbc.sql("""
                insert into notifications (id, recipient_user_id, elderly_profile_id, incident_id, kind, channel, title, body, status, sent_at)
                values (:id, :u, :s, :i, :k, :c, :t, :b, :st, :sent)
                on conflict do nothing
                """).param("id", id).param("u", user).param("s", senior).param("i", incident).param("k", m.kind())
                .param("c", channel).param("t", m.title()).param("b", m.body()).param("st", status)
                .param("sent", sentAt == null ? null : java.sql.Timestamp.from(sentAt)).update();
        return n == 1 ? id : null;
    }

    /** Job body. Idempotent: does nothing unless the email is still PENDING. */
    @Transactional
    public void sendEmail(UUID notificationId) throws Exception {
        record Row(String status, String to, String title, String body, int attempts) {}
        Row r = jdbc.sql("""
                select n.status, u.email, n.title, n.body, n.attempts from notifications n join users u on u.id = n.recipient_user_id
                where n.id = :id for update of n
                """).param("id", notificationId)
                .query((rs, i) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5)))
                .optional().orElse(null);
        if (r == null || !"PENDING".equals(r.status())) return;
        if (!email.isConfigured()) {
            update(notificationId, "NOT_CONFIGURED", "No email provider configured (SMTP_HOST / APP_NOTIFICATIONS_EMAIL_FROM)", false);
            return;
        }
        try {
            email.send(r.to(), r.title(), r.body());
            update(notificationId, "SENT", null, true);
        } catch (Exception e) {
            log.warn("Email {} failed (attempt {}): {}", notificationId, r.attempts() + 1, e.getMessage());
            boolean last = r.attempts() + 1 >= EMAIL_MAX_ATTEMPTS;
            update(notificationId, last ? "FAILED" : "PENDING", e.getClass().getSimpleName() + ": " + e.getMessage(), false);
            if (!last) {
                // Record the error (this transaction commits) and schedule our own retry with backoff: 1, 2, 4, 8 min.
                Instant retryAt = clock.instant().plusSeconds(60L << r.attempts());
                jobs.enqueue(JOB_EMAIL, Map.of("notificationId", notificationId.toString()), retryAt,
                        "email:" + notificationId + ":" + (r.attempts() + 1), EMAIL_MAX_ATTEMPTS);
            }
        }
    }

    private void update(UUID id, String status, String error, boolean sent) {
        jdbc.sql("""
                update notifications set status = :st, attempts = attempts + 1, last_error = :e,
                       sent_at = case when :sent then now() else sent_at end
                where id = :id
                """).param("st", status).param("e", error == null ? null : error.substring(0, Math.min(error.length(), 500)))
                .param("sent", sent).param("id", id).update();
    }

    // ---------- inbox ----------

    public record InboxItem(UUID id, UUID seniorId, UUID incidentId, String kind, String title, String body, Instant createdAt, Instant readAt) {}

    public List<InboxItem> inbox(User user, int limit) {
        return jdbc.sql("""
                select id, elderly_profile_id, incident_id, kind, title, body, created_at, read_at from notifications
                where recipient_user_id = :u and channel = 'IN_APP' order by created_at desc limit :l
                """).param("u", user.getId()).param("l", Math.min(Math.max(limit, 1), 100))
                .query((rs, i) -> new InboxItem(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
                        rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant(),
                        rs.getTimestamp(8) == null ? null : rs.getTimestamp(8).toInstant()))
                .list();
    }

    public void markRead(User user, UUID id) {
        jdbc.sql("update notifications set read_at = coalesce(read_at, now()) where id = :id and recipient_user_id = :u")
                .param("id", id).param("u", user.getId()).update();
    }

    /** Delivery status per channel for an incident, so nobody is told "family was emailed" when they weren't. */
    public record DeliveryView(String recipientName, String channel, String status, String lastError, Instant sentAt, Instant readAt) {}

    public List<DeliveryView> deliveries(UUID incidentId) {
        return jdbc.sql("""
                select u.full_name, n.channel, n.status, n.last_error, n.sent_at, n.read_at
                from notifications n join users u on u.id = n.recipient_user_id where n.incident_id = :i order by n.created_at, n.channel
                """).param("i", incidentId)
                .query((rs, i) -> new DeliveryView(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant(),
                        rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant()))
                .list();
    }
}
