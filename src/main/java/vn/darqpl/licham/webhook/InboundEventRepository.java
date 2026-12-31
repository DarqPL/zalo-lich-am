package vn.darqpl.licham.webhook;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class InboundEventRepository {

    private final JdbcClient jdbcClient;

    public InboundEventRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * @return {@code true} when the event is new, {@code false} when it was already processed
     * (Zalo retried a webhook delivery).
     */
    public boolean tryInsert(String eventId, String chatId, String eventName) {
        int rows = jdbcClient.sql("""
                        insert into inbound_event (event_id, chat_id, event_name)
                        values (:eventId, :chatId, :eventName)
                        on conflict (event_id) do nothing
                        """)
                .param("eventId", eventId)
                .param("chatId", chatId)
                .param("eventName", eventName)
                .update();
        return rows > 0;
    }
}
