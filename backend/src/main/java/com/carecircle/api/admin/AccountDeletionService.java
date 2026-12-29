package com.carecircle.api.admin;

import com.carecircle.api.admin.OwnerDtos.*;
import com.carecircle.api.audit.AuditService;
import com.carecircle.api.audit.AuditService.Entry;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.User;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes an account for good. The row stays, emptied, because past emergencies, consents and the audit
 * log point at it; the name, email, phone, password, sessions, location and inbox are erased. The email
 * and phone can be used to sign up again.
 *
 * A parent's profile is never left with nobody looking after it: if another family member is connected,
 * the parent is handed to them; if nobody else is, the parent's profile, health data, medicines,
 * contacts and calls are erased too. The owner sees which one it is before agreeing.
 *
 * Refused while someone is depending on the account: a running emergency, a visit under way, or an open
 * alert about a parent who would be erased.
 */
@Service
public class AccountDeletionService {
    /** Satisfies the phone format check and can never be dialled. */
    private static final String NO_PHONE = "+10000000";

    private final JdbcClient jdbc;
    private final AuditService audit;
    private final Clock clock;

    public AccountDeletionService(JdbcClient jdbc, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    private record Target(UUID id, String role, String name) {}

    private record Heir(UUID relationshipId, String name) {}

    private record Plan(DeletionPreview preview, Map<UUID, Heir> heirs) {}

    @Transactional(readOnly = true)
    public DeletionPreview preview(User owner, UUID id) {
        AccountQueryService.requireOwner(owner);
        return plan(target(owner, id, false)).preview();
    }

    @Transactional
    public void delete(User owner, UUID id, DeleteAccountRequest req) {
        AccountQueryService.requireOwner(owner);
        // Owners are locked in one order, so two owners deleting each other can't both succeed.
        List<UUID> owners = jdbc.sql("select id from users where role = 'ADMIN' and status = 'ACTIVE' and deleted_at is null order by id for update")
                .query(UUID.class).list();
        if (!owners.contains(owner.getId())) throw ApiException.unauthorized("Account is not active");
        Target t = target(owner, id, true);
        // Locking the parents first means nobody can join or leave the family while we decide who takes over.
        jdbc.sql("""
                select p.id from elderly_profiles p where p.deleted_at is null and exists (select 1 from family_relationships f
                where f.elderly_profile_id = p.id and f.user_id = :u and f.status = 'ACTIVE') order by p.id for update
                """).param("u", id).query(UUID.class).list();
        // A helper is taken off the list and off open requests before we look for a job under way. An accept
        // happening right now either finished first (and stops us) or finds its request gone.
        jdbc.sql("select id from responders where user_id = :u for update").param("u", id).query(UUID.class).list();
        closeOpenRequests(id);

        Plan plan = plan(t);
        DeletionPreview p = plan.preview();
        if (!p.blockers().isEmpty()) throw ApiException.conflict("ACCOUNT_IN_USE", p.blockers().getFirst().text());
        List<UUID> erased = p.parentsErased().stream().map(ParentEffect::id).toList();
        if (!new HashSet<>(erased).equals(new HashSet<>(req.parentsErased()))) {
            throw ApiException.conflict("DELETION_CHANGED", "This family has changed since you opened this. Check what will be deleted and confirm again.");
        }

        plan.heirs().forEach((parent, heir) -> handOver(id, parent, heir));
        jdbc.sql("""
                update family_relationships set status = 'REMOVED', is_primary = false, updated_at = now(), version = version + 1
                where user_id = :u and status = 'ACTIVE'
                """).param("u", id).update();
        for (UUID parent : erased) {
            eraseParent(parent);
            audit.record(Entry.of(owner.getId(), "SENIOR_ERASED", "elderly_profile", parent, parent));
        }
        eraseUser(id);
        audit.record(Entry.of(owner.getId(), "ACCOUNT_DELETED", "user", id, null)
                .withDetails(Map.of("role", t.role(), "reason", req.reason().trim(), "parentsErased", erased.size(), "handedOver", plan.heirs().size())));
    }

    /** What must be finished first. Also used before blocking, so nobody loses a helper who is on the way. */
    List<Blocker> liveWork(UUID userId) {
        List<Blocker> out = new ArrayList<>();
        if (exists("select 1 from sos_requests where requested_by = :id and source = 'SELF' and ended_at is null", userId)) {
            out.add(new Blocker("They have an emergency running right now. Finish or close it first.", "/ops"));
        }
        if (exists("""
                select 1 from sos_offers o join responders r on r.id = o.responder_id
                where r.user_id = :id and o.status in ('ACCEPTED','ARRIVED','TO_HOSPITAL')""", userId)
                || exists("""
                select 1 from responder_assignments a join responders r on r.id = a.responder_id
                where r.user_id = :id and a.status in ('ACCEPTED','ARRIVED')""", userId)) {
            out.add(new Blocker("They are helping someone right now. Find someone else for that person, or wait until it is finished.", "/ops"));
        }
        return out;
    }

    private Target target(User owner, UUID id, boolean lock) {
        if (owner.getId().equals(id)) throw ApiException.badRequest("CANNOT_CHANGE_SELF", "You can't delete the account you are signed in with");
        return jdbc.sql("select id, role, full_name from users where id = :id and deleted_at is null" + (lock ? " for update" : ""))
                .param("id", id).query((rs, i) -> new Target(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)))
                .optional().orElseThrow(() -> ApiException.notFound("Account"));
    }

    private Plan plan(Target t) {
        List<Blocker> blockers = new ArrayList<>(liveWork(t.id()));
        List<ParentEffect> erased = new ArrayList<>();
        List<HandOver> handOvers = new ArrayList<>();
        Map<UUID, Heir> heirs = new java.util.LinkedHashMap<>();
        record P(UUID id, String name, boolean primary) {}
        List<P> parents = jdbc.sql("""
                select p.id, p.full_name, f.is_primary from family_relationships f join elderly_profiles p on p.id = f.elderly_profile_id
                where f.user_id = :u and f.status = 'ACTIVE' and p.deleted_at is null order by p.created_at
                """).param("u", t.id()).query((rs, i) -> new P(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3))).list();
        for (P p : parents) {
            // Whoever already manages the family comes first, then the one who is alerted first. A blocked account can't look after anyone.
            Optional<Heir> heir = jdbc.sql("""
                    select f.id, u.full_name from family_relationships f join users u on u.id = f.user_id
                    where f.elderly_profile_id = :p and f.user_id <> :u and f.status = 'ACTIVE' and u.status = 'ACTIVE' and u.deleted_at is null
                    order by f.is_primary desc, f.can_manage_family desc, f.alert_priority, f.created_at limit 1
                    """).param("p", p.id()).param("u", t.id()).query((rs, i) -> new Heir(rs.getObject(1, UUID.class), rs.getString(2))).optional();
            if (heir.isEmpty()) {
                erased.add(new ParentEffect(p.id(), p.name()));
                if (exists("select 1 from sos_requests where elderly_profile_id = :id and ended_at is null", p.id())) {
                    blockers.add(new Blocker(p.name() + " has an emergency running right now. Finish or close it first.", "/ops"));
                }
                jdbc.sql("select id, reference from incidents where elderly_profile_id = :id and status <> 'RESOLVED' order by created_at")
                        .param("id", p.id()).query((rs, i) -> new Blocker("Alert " + rs.getString(2) + " about " + p.name() + " is still open. Close it first.",
                                "/ops/incidents/" + rs.getObject(1, UUID.class))).list().forEach(blockers::add);
            } else if (p.primary()) {
                heirs.put(p.id(), heir.get());
                handOvers.add(new HandOver(p.id(), p.name(), heir.get().name()));
            }
        }
        return new Plan(new DeletionPreview(t.id(), t.name(), blockers, erased, handOvers), heirs);
    }

    /** The new main person can do everything the old one could, except see health data they weren't already allowed to see. */
    private void handOver(UUID from, UUID parent, Heir heir) {
        jdbc.sql("update family_relationships set is_primary = false where elderly_profile_id = :p and user_id = :u and status = 'ACTIVE'")
                .param("p", parent).param("u", from).update();
        jdbc.sql("""
                update family_relationships set is_primary = true, can_manage_family = true, can_manage_schedule = true, receives_alerts = true,
                       alert_priority = 1, updated_at = now(), version = version + 1 where id = :id
                """).param("id", heir.relationshipId()).update();
    }

    private void closeOpenRequests(UUID userId) {
        jdbc.sql("""
                update sos_offers set status = 'DECLINED', ended_at = :now
                where status = 'OFFERED' and responder_id in (select id from responders where user_id = :u)
                """).param("now", Timestamp.from(clock.instant())).param("u", userId).update();
        // The round's own timer moves on to the next nearest person.
        jdbc.sql("""
                update responder_assignments set status = 'DECLINED', responded_at = :now, reason = 'Account closed', version = version + 1
                where status = 'OFFERED' and responder_id in (select id from responders where user_id = :u)
                """).param("now", Timestamp.from(clock.instant())).param("u", userId).update();
    }

    private void eraseUser(UUID id) {
        run("delete from refresh_tokens where user_id = :id", id);
        run("delete from password_reset_tokens where user_id = :id", id);
        run("delete from notifications where recipient_user_id = :id", id);
        run("delete from wellness_consents where user_id = :id", id); // mood entries go with it
        run("delete from breakfree_consents where user_id = :id", id); // habits, tasks, focus and screen time go with it
        run("update family_invitations set revoked_at = now(), updated_at = now() where invited_by = :id and accepted_at is null and revoked_at is null", id);
        run("update family_invitations set email = 'deleted@deleted.invalid', phone_e164 = null, updated_at = now() where accepted_by = :id", id);
        run("update incidents set assigned_to = null, updated_at = now(), version = version + 1 where assigned_to = :id and status <> 'RESOLVED'", id);
        run("""
                update sos_requests set person_name = 'Deleted account', contact_phone = null, latitude = null, longitude = null,
                       location_accuracy_m = null, location_source = null, outcome_note = null where requested_by = :id and source = 'SELF'""", id);
        run("""
                update responders set phone_e164 = '%s', city = 'Deleted', organisation_name = case when kind = 'HOSPITAL' then 'Deleted' end,
                       verification_status = 'SUSPENDED', verification_note = null, available = false, latitude = null, longitude = null,
                       geohash = null, location_accuracy_m = null, location_updated_at = null, updated_at = now(), version = version + 1
                where user_id = :id""".formatted(NO_PHONE), id);
        run("""
                update users set full_name = 'Deleted account', email = 'deleted-' || id || '@deleted.invalid', phone_e164 = null,
                       password_hash = null, staff_permissions = '{}', status = 'SUSPENDED', deleted_at = now(), updated_at = now(),
                       version = version + 1 where id = :id""", id);
    }

    /** Consent records stay (proof that calls were allowed), as do the bare facts of past alerts; the words in them go. */
    private void eraseParent(UUID id) {
        run("delete from sos_buttons where elderly_profile_id = :id", id);
        run("delete from medication_logs where elderly_profile_id = :id", id);
        run("delete from medications where elderly_profile_id = :id", id);
        run("delete from health_profiles where elderly_profile_id = :id", id);
        run("delete from emergency_contacts where elderly_profile_id = :id", id);
        run("delete from family_invitations where elderly_profile_id = :id", id);
        run("delete from notifications where elderly_profile_id = :id", id);
        run("update family_relationships set status = 'REMOVED', is_primary = false, updated_at = now(), version = version + 1 where elderly_profile_id = :id and status = 'ACTIVE'", id);
        run("update call_schedules set enabled = false, updated_at = now(), version = version + 1 where elderly_profile_id = :id", id);
        run("""
                update wellness_checkins set outcome_note = null, needs_attention = false, updated_at = now(), version = version + 1,
                       state = case when state in ('SCHEDULED','CALLING','IN_CONVERSATION','RETRY_WAIT') then 'SKIPPED_PAUSED' else state end
                where elderly_profile_id = :id""", id);
        run("""
                update call_sessions set state = '{}', transcript = null, summary_text = null, distress_phrases = '{}', concerns = '{}', updated_at = now()
                where call_attempt_id in (select a.id from call_attempts a join wellness_checkins c on c.id = a.checkin_id where c.elderly_profile_id = :id)""", id);
        run("update incident_events set note = null where incident_id in (select id from incidents where elderly_profile_id = :id)", id);
        run("update responder_assignments set outcome_note = null, reason = null where incident_id in (select id from incidents where elderly_profile_id = :id)", id);
        run("update incidents set detail = null, resolution_note = null, updated_at = now(), version = version + 1 where elderly_profile_id = :id", id);
        run("""
                update sos_requests set person_name = 'Deleted', contact_phone = null, latitude = null, longitude = null,
                       location_accuracy_m = null, location_source = null, outcome_note = null where elderly_profile_id = :id""", id);
        run("""
                update elderly_profiles set full_name = 'Deleted', preferred_name = 'Deleted', honorific = null, date_of_birth = null, gender = null,
                       phone_e164 = '%s', alt_phone_e164 = null, address_line1 = 'Deleted', address_line2 = null, locality = null, city = 'Deleted',
                       state = 'Deleted', postal_code = '000000', latitude = null, longitude = null, access_notes = null, status = 'INACTIVE',
                       deleted_at = now(), updated_at = now(), version = version + 1 where id = :id""".formatted(NO_PHONE), id);
    }

    private void run(String sql, UUID id) {
        jdbc.sql(sql).param("id", id).update();
    }

    private boolean exists(String sql, UUID id) {
        return jdbc.sql("select exists (" + sql + ")").param("id", id).query(Boolean.class).single();
    }
}
