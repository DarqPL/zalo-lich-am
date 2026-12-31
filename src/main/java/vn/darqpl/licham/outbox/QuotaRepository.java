package vn.darqpl.licham.outbox;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Monthly outgoing-message ledger. Zalo's Basic plan allows 3,000 sendMessage calls per bot per
 * month; every delivered message (including split parts) consumes one unit.
 */
@Repository
public class QuotaRepository {

    private final JdbcClient jdbcClient;

    public QuotaRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Atomically reserves one message in the given month.
     *
     * @return {@code true} if a unit was reserved, {@code false} if the monthly limit is exhausted
     */
    public boolean reserve(String monthKey, int limit) {
        return jdbcClient.sql("""
                        insert into quota_usage (month_key, used)
                        values (:monthKey, 1)
                        on conflict (month_key) do update
                            set used = quota_usage.used + 1,
                                updated_at = now()
                            where quota_usage.used < :limit
                        returning used
                        """)
                .param("monthKey", monthKey)
                .param("limit", limit)
                .query(Integer.class)
                .optional()
                .isPresent();
    }

    /** Gives back a reserved unit when the send failed. */
    public void refund(String monthKey) {
        jdbcClient.sql("""
                        update quota_usage
                        set used = greatest(used - 1, 0), updated_at = now()
                        where month_key = :monthKey
                        """)
                .param("monthKey", monthKey)
                .update();
    }

    public int used(String monthKey) {
        return jdbcClient.sql("select used from quota_usage where month_key = :monthKey")
                .param("monthKey", monthKey)
                .query(Integer.class)
                .optional()
                .orElse(0);
    }
}
