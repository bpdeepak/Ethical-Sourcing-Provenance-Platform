package com.ethicalsource.notification.inbox;

import com.ethicalsource.platform.security.CurrentUser;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class InboxQueries {

    /** The one visibility rule, for every read and write; {@code n} is the notification. */
    static final String VISIBLE = "(n.audience_type, n.audience_key) IN (:audiences)";

    private static final String FROM = """
            FROM notification n
            LEFT JOIN notification_read r ON r.notification_id = n.id AND r.user_id = :user
            WHERE\s""" + VISIBLE;

    private static final String SELECT = "SELECT n.*, r.user_id IS NOT NULL AS read\n" + FROM;

    private final JdbcClient jdbc;

    InboxQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Newest first. */
    public Page<NotificationResponse> list(CurrentUser user, boolean unreadOnly, int page, int size) {
        var pageable = PageRequest.of(page, size);
        var filter = unreadOnly ? " AND r.user_id IS NULL" : "";
        var rows = query(SELECT + filter + " ORDER BY n.created_at DESC, n.id DESC LIMIT :size OFFSET :offset", user)
                .param("size", size)
                .param("offset", pageable.getOffset())
                .query(InboxQueries::map)
                .list();
        long total = query("SELECT count(*)\n" + FROM + filter, user).query(Long.class).single();
        return new PageImpl<>(rows, pageable, total);
    }

    public long unreadCount(CurrentUser user) {
        return query("SELECT count(*)\n" + FROM + " AND r.user_id IS NULL", user).query(Long.class).single();
    }

    /** Empty both for an unknown id and for someone else's. */
    public Optional<NotificationResponse> find(CurrentUser user, UUID id) {
        return query(SELECT + " AND n.id = :id", user).param("id", id).query(InboxQueries::map).optional();
    }

    private JdbcClient.StatementSpec query(String sql, CurrentUser user) {
        return jdbc.sql(sql).param("user", user.userId()).param("audiences", audienceRows(user));
    }

    static List<Object[]> audienceRows(CurrentUser user) {
        return Audience.of(user).stream().map(a -> new Object[] {a.type().name(), a.key()}).toList();
    }

    private static NotificationResponse map(ResultSet rs, int row) throws SQLException {
        var severity = rs.getString("severity");
        return new NotificationResponse(rs.getObject("id", UUID.class),
                NotificationKind.valueOf(rs.getString("kind")),
                severity == null ? null : Severity.valueOf(severity),
                rs.getString("title"), rs.getString("body"), rs.getString("subject_type"),
                rs.getString("subject_id"), rs.getString("supplier_id"),
                instant(rs, "occurred_at"), instant(rs, "created_at"), rs.getBoolean("read"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }
}
