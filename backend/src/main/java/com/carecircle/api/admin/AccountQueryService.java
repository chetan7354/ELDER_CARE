package com.carecircle.api.admin;

import com.carecircle.api.admin.OwnerDtos.*;
import com.carecircle.api.common.ApiException;
import com.carecircle.api.identity.Role;
import com.carecircle.api.identity.User;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The owner's numbers and account lists. Deleted accounts are never counted or listed. No health data here. */
@Service
public class AccountQueryService {
    static final int PAGE_SIZE = 20;

    private final JdbcClient jdbc;
    private final Clock clock;

    public AccountQueryService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    static void requireOwner(User u) {
        if (u.getRole() != Role.ADMIN) throw ApiException.forbidden("Administrator only");
    }

    @Transactional(readOnly = true)
    public Overview overview(User owner) {
        requireOwner(owner);
        return jdbc.sql("""
                with u as (select id, role, status, created_at from users where deleted_at is null),
                     h as (select r.kind, r.verification_status as v, r.available, u.status from responders r join u on u.id = r.user_id),
                     p as (select status from elderly_profiles where deleted_at is null)
                select (select count(*) from u where role = 'FAMILY'),
                       (select count(*) from p), (select count(*) from p where status = 'ACTIVE'),
                       (select count(*) from h where kind = 'PERSON'),
                       (select count(*) from h where kind = 'PERSON' and v = 'VERIFIED'),
                       (select count(*) from h where kind = 'PERSON' and v = 'PENDING'),
                       (select count(*) from h where kind = 'HOSPITAL'),
                       (select count(*) from h where kind = 'HOSPITAL' and v = 'VERIFIED'),
                       (select count(*) from h where kind = 'HOSPITAL' and v = 'PENDING'),
                       (select count(*) from h where available and v = 'VERIFIED' and status = 'ACTIVE'),
                       (select count(*) from u where role in ('ADMIN','OPS_AGENT')),
                       (select count(*) from u where status = 'SUSPENDED'),
                       (select count(*) from u where created_at > :week),
                       (select count(*) from sos_requests where ended_at is null),
                       (select count(*) from incidents where status <> 'RESOLVED')
                """).param("week", Timestamp.from(clock.instant().minus(Duration.ofDays(7))))
                .query((rs, i) -> new Overview(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6),
                        rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getLong(10), rs.getLong(11), rs.getLong(12), rs.getLong(13),
                        rs.getLong(14), rs.getLong(15))).single();
    }

    /** show: ALL, PENDING (helpers and hospitals waiting for verification) or BLOCKED. */
    @Transactional(readOnly = true)
    public AccountPage list(User owner, String kind, String q, String show, int page) {
        requireOwner(owner);
        String who = switch (kind) {
            case "FAMILY" -> "u.role = 'FAMILY'";
            case "HELPER" -> "u.role = 'RESPONDER' and r.kind = 'PERSON'";
            case "HOSPITAL" -> "u.role = 'RESPONDER' and r.kind = 'HOSPITAL'";
            case "TEAM" -> "u.role in ('ADMIN','OPS_AGENT')";
            default -> throw ApiException.badRequest("INVALID_KIND", "Unknown kind of account");
        };
        String only = switch (show) {
            case "ALL" -> "";
            case "PENDING" -> " and r.verification_status = 'PENDING'";
            case "BLOCKED" -> " and u.status = 'SUSPENDED'";
            default -> throw ApiException.badRequest("INVALID_FILTER", "Unknown filter");
        };
        // The fragments above are constants; what the owner typed is only ever a parameter.
        String from = " from users u left join responders r on r.user_id = u.id where u.deleted_at is null and " + who + only + """
                 and (:q = '' or u.full_name ilike :like or u.email ilike :like or u.phone_e164 like :like
                      or r.phone_e164 like :like or r.organisation_name ilike :like or r.city ilike :like
                      or exists (select 1 from family_relationships f join elderly_profiles p on p.id = f.elderly_profile_id
                                 where f.user_id = u.id and f.status = 'ACTIVE' and p.deleted_at is null
                                   and (p.full_name ilike :like or p.preferred_name ilike :like or p.phone_e164 like :like or p.city ilike :like)))
                """;
        String text = q.trim();
        String like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        int pageNo = Math.clamp(page, 0, 100_000);
        long total = jdbc.sql("select count(*)" + from).param("q", text).param("like", like).query(Long.class).single();
        List<AccountView> rows = jdbc.sql("""
                select u.id, u.role, u.full_name, u.email, coalesce(u.phone_e164, r.phone_e164), u.status, u.created_at, u.last_login_at,
                       r.id, r.kind, r.organisation_name, r.city, r.verification_status, r.verification_note,
                       (select full_name from users v where v.id = r.verified_by), r.verified_at, r.available, r.has_vehicle,
                       (select count(*) from responder_assignments a where a.responder_id = r.id and a.status = 'COMPLETED')
                       + (select count(*) from sos_offers o where o.responder_id = r.id and o.status = 'COMPLETED')
                """ + from + """
                 order by case when r.verification_status = 'PENDING' then 0 else 1 end, u.created_at desc, u.id limit :n offset :skip
                """).param("q", text).param("like", like).param("n", PAGE_SIZE).param("skip", (long) pageNo * PAGE_SIZE)
                .query((rs, i) -> row(rs, kind, owner)).list();
        Map<UUID, List<ParentLine>> parents = "FAMILY".equals(kind) ? parentsOf(rows.stream().map(AccountView::id).toList()) : Map.of();
        return new AccountPage(rows.stream().map(a -> new AccountView(a.id(), a.kind(), a.role(), a.fullName(), a.email(), a.phone(), a.status(),
                a.createdAt(), a.lastLoginAt(), a.self(), parents.getOrDefault(a.id(), List.of()), a.helper())).toList(), total, pageNo, PAGE_SIZE);
    }

    private static AccountView row(ResultSet rs, String kind, User owner) throws SQLException {
        UUID id = rs.getObject(1, UUID.class), responder = rs.getObject(9, UUID.class);
        HelperLine h = responder == null ? null : new HelperLine(responder, rs.getString(11), rs.getString(12), rs.getString(13),
                rs.getString(14), rs.getString(15), ts(rs, 16), rs.getBoolean(17), rs.getBoolean(18), rs.getLong(19));
        return new AccountView(id, kind, rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                ts(rs, 7), ts(rs, 8), id.equals(owner.getId()), List.of(), h);
    }

    private Map<UUID, List<ParentLine>> parentsOf(List<UUID> users) {
        Map<UUID, List<ParentLine>> out = new HashMap<>();
        if (users.isEmpty()) return out;
        jdbc.sql("""
                select f.user_id, p.id, p.full_name, p.city, f.relationship, f.is_primary, p.status
                from family_relationships f join elderly_profiles p on p.id = f.elderly_profile_id
                where f.user_id in (:users) and f.status = 'ACTIVE' and p.deleted_at is null order by p.created_at
                """).param("users", users).query((rs, i) -> out.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
                .add(new ParentLine(rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getString(7)))).list();
        return out;
    }

    private static Instant ts(ResultSet rs, int i) throws SQLException {
        Timestamp t = rs.getTimestamp(i);
        return t == null ? null : t.toInstant();
    }
}
