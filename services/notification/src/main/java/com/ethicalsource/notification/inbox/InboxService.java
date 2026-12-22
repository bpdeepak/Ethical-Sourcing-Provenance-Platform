package com.ethicalsource.notification.inbox;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.web.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Read state, which is per user even for a shared audience. */
@Service
public class InboxService {

    private static final String INSERT = """
            INSERT INTO notification_read (user_id, notification_id, read_at)
            SELECT :user, n.id, :now FROM notification n
            WHERE\s""" + InboxQueries.VISIBLE;

    private final JdbcClient jdbc;
    private final Clock clock;

    InboxService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void markRead(CurrentUser user, UUID id) {
        // the no-op update counts an already read row, so zero means not visible
        int rows = insert(" AND n.id = :id ON CONFLICT (user_id, notification_id) "
                + "DO UPDATE SET read_at = notification_read.read_at", user)
                .param("id", id)
                .update();
        if (rows == 0) {
            throw new NotFoundException("No such notification");
        }
    }

    public void markAllRead(CurrentUser user, Instant before) {
        insert(" AND n.created_at <= :before ON CONFLICT DO NOTHING", user)
                .param("before", before.atOffset(ZoneOffset.UTC))
                .update();
    }

    private JdbcClient.StatementSpec insert(String rest, CurrentUser user) {
        return jdbc.sql(INSERT + rest)
                .param("user", user.userId())
                .param("audiences", InboxQueries.audienceRows(user))
                .param("now", clock.instant().atOffset(ZoneOffset.UTC));
    }
}
