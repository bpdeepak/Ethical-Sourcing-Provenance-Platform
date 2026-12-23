package com.ethicalsource.notification.inbox;

import java.time.Clock;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class PreferenceService {

    private final JdbcClient jdbc;
    private final Clock clock;

    PreferenceService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** The saved preference, or the default. */
    public Preference forUser(String userId) {
        return jdbc.sql("SELECT email_enabled, min_severity FROM preference WHERE user_id = :user")
                .param("user", userId)
                .query((rs, row) -> new Preference(rs.getBoolean("email_enabled"),
                        Severity.valueOf(rs.getString("min_severity"))))
                .optional()
                .orElse(Preference.DEFAULT);
    }

    public void save(String userId, Preference preference) {
        jdbc.sql("""
                INSERT INTO preference (user_id, email_enabled, min_severity, updated_at)
                VALUES (:user, :enabled, :severity, :now)
                ON CONFLICT (user_id) DO UPDATE SET email_enabled = excluded.email_enabled,
                        min_severity = excluded.min_severity, updated_at = excluded.updated_at""")
                .param("user", userId)
                .param("enabled", preference.emailEnabled())
                .param("severity", preference.minSeverity().name())
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .update();
    }
}
