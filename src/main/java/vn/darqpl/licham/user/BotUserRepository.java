package vn.darqpl.licham.user;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class BotUserRepository {

    private final JdbcClient jdbcClient;

    public BotUserRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Records a Zalo user seen in a webhook event. The display name is refreshed when present.
     *
     * @return {@code true} if this is the first time the user is seen, {@code false} otherwise
     */
    public boolean touch(String zaloUserId, String displayName) {
        boolean existed = jdbcClient.sql("select exists(select 1 from bot_user where zalo_user_id = :userId)")
                .param("userId", zaloUserId)
                .query(Boolean.class)
                .single();
        String name = displayName == null ? "" : displayName.strip();
        if (name.length() > 255) {
            name = name.substring(0, 255);
        }
        jdbcClient.sql("""
                        insert into bot_user (zalo_user_id, display_name)
                        values (:userId, :name)
                        on conflict (zalo_user_id) do update
                            set last_seen_at = now(),
                                display_name = case
                                    when excluded.display_name <> '' then excluded.display_name
                                    else bot_user.display_name
                                end
                        """)
                .param("userId", zaloUserId)
                .param("name", name)
                .update();
        return !existed;
    }
}
