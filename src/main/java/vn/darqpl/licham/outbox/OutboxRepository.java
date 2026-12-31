package vn.darqpl.licham.outbox;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OutboxRepository {

    public static final int MAX_BODY_LENGTH = 2000;

    private final JdbcClient jdbcClient;

    public OutboxRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Inserts a pending message. Duplicate {@code dedupeKey} values are ignored, which is what makes
     * command replies and reminders safe against webhook retries and overlapping scheduler runs.
     */
    public boolean enqueue(String chatId, String kind, String dedupeKey, String body, Instant now) {
        int rows = jdbcClient.sql("""
                        insert into outbound_message (chat_id, kind, dedupe_key, body, next_attempt_at)
                        values (:chatId, :kind, :dedupeKey, :body, :now)
                        on conflict (dedupe_key) do nothing
                        """)
                .param("chatId", chatId)
                .param("kind", kind)
                .param("dedupeKey", dedupeKey)
                .param("body", truncate(body, MAX_BODY_LENGTH))
                .param("now", ts(now))
                .update();
        return rows > 0;
    }

    /**
     * Locks the next due message using {@code FOR UPDATE SKIP LOCKED}. Must be called inside a
     * transaction; the row lock is held until the message is sent and the transaction commits.
     */
    public Optional<OutboxMessage> lockNextDue(Instant now) {
        return jdbcClient.sql("""
                        select id, chat_id, kind, dedupe_key, body, attempts
                        from outbound_message
                        where status = 'PENDING' and next_attempt_at <= :now
                        order by next_attempt_at, id
                        limit 1
                        for update skip locked
                        """)
                .param("now", ts(now))
                .query((rs, rowNum) -> new OutboxMessage(
                        rs.getLong("id"),
                        rs.getString("chat_id"),
                        rs.getString("kind"),
                        rs.getString("dedupe_key"),
                        rs.getString("body"),
                        rs.getInt("attempts")))
                .optional();
    }

    public void markSent(long id, Instant now) {
        jdbcClient.sql("""
                        update outbound_message
                        set status = 'SENT', sent_at = :now, attempts = attempts + 1, last_error = null
                        where id = :id
                        """)
                .param("now", ts(now))
                .param("id", id)
                .update();
    }

    public void markRetry(long id, int attempts, Instant nextAttemptAt, String error) {
        jdbcClient.sql("""
                        update outbound_message
                        set attempts = :attempts, next_attempt_at = :nextAttemptAt, last_error = :error
                        where id = :id and status = 'PENDING'
                        """)
                .param("attempts", attempts)
                .param("nextAttemptAt", ts(nextAttemptAt))
                .param("error", truncate(error, 500))
                .param("id", id)
                .update();
    }

    public void markDead(long id, int attempts, String error) {
        jdbcClient.sql("""
                        update outbound_message
                        set status = 'DEAD', attempts = :attempts, last_error = :error
                        where id = :id
                        """)
                .param("attempts", attempts)
                .param("error", truncate(error, 500))
                .param("id", id)
                .update();
    }

    public Optional<String> findStatusByDedupeKey(String dedupeKey) {
        return jdbcClient.sql("select status from outbound_message where dedupe_key = :dedupeKey")
                .param("dedupeKey", dedupeKey)
                .query(String.class)
                .optional();
    }

    private static OffsetDateTime ts(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
