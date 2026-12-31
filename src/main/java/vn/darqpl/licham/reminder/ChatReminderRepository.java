package vn.darqpl.licham.reminder;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ChatReminderRepository {

    private static final String SELECT_COLUMNS = "id, chat_id, title, lunar_day, lunar_month, created_by";

    private final JdbcClient jdbcClient;

    public ChatReminderRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * @return {@code true} if inserted, {@code false} if the same reminder already exists in the chat.
     */
    public boolean add(String chatId, String title, int lunarDay, int lunarMonth, String createdBy) {
        int rows = jdbcClient.sql("""
                        insert into chat_reminder (chat_id, title, lunar_day, lunar_month, created_by)
                        values (:chatId, :title, :lunarDay, :lunarMonth, :createdBy)
                        on conflict (chat_id, title, lunar_day, lunar_month) do nothing
                        """)
                .param("chatId", chatId)
                .param("title", title)
                .param("lunarDay", lunarDay)
                .param("lunarMonth", lunarMonth)
                .param("createdBy", createdBy)
                .update();
        return rows > 0;
    }

    public List<ChatReminder> listByChat(String chatId) {
        return jdbcClient.sql("select " + SELECT_COLUMNS + " from chat_reminder where chat_id = :chatId order by id")
                .param("chatId", chatId)
                .query(ChatReminderRepository::map)
                .list();
    }

    public List<ChatReminder> listAll() {
        return jdbcClient.sql("select " + SELECT_COLUMNS + " from chat_reminder order by id")
                .query(ChatReminderRepository::map)
                .list();
    }

    public boolean deleteByIdAndChat(long id, String chatId) {
        return jdbcClient.sql("delete from chat_reminder where id = :id and chat_id = :chatId")
                .param("id", id)
                .param("chatId", chatId)
                .update() > 0;
    }

    public int deleteAllByChat(String chatId) {
        return jdbcClient.sql("delete from chat_reminder where chat_id = :chatId")
                .param("chatId", chatId)
                .update();
    }

    private static ChatReminder map(ResultSet rs, int rowNum) throws SQLException {
        return new ChatReminder(
                rs.getLong("id"),
                rs.getString("chat_id"),
                rs.getString("title"),
                rs.getInt("lunar_day"),
                rs.getInt("lunar_month"),
                rs.getString("created_by"));
    }
}
