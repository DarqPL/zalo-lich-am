package vn.darqpl.licham;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import vn.darqpl.licham.bot.WebhookService;
import vn.darqpl.licham.outbox.OutboxRepository;
import vn.darqpl.licham.outbox.OutboxWorker;
import vn.darqpl.licham.outbox.QuotaRepository;
import vn.darqpl.licham.reminder.ChatReminder;
import vn.darqpl.licham.reminder.ChatReminderRepository;
import vn.darqpl.licham.reminder.ReminderScheduler;

/**
 * End-to-end tests against a real PostgreSQL database (Flyway migrations included) started by
 * Testcontainers. Run with {@code mvn verify}; Docker must be available, no external database or
 * SPRING_DATASOURCE_* variables are needed.
 *
 * <p>Scheduling is effectively disabled in this context; no Zalo token is configured, so the Zalo
 * client runs in dry-run mode and reports every send as delivered.</p>
 */
@SpringBootTest(properties = {
        "app.reminder.cron=-",
        "app.outbox.poll-interval-ms=3600000",
        "app.zalo.token="
})
@Testcontainers
class BotFlowIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    private WebhookService webhookService;
    @Autowired
    private ChatReminderRepository reminderRepository;
    @Autowired
    private OutboxRepository outboxRepository;
    @Autowired
    private OutboxWorker outboxWorker;
    @Autowired
    private QuotaRepository quotaRepository;
    @Autowired
    private ReminderScheduler reminderScheduler;
    @Autowired
    private JdbcClient jdbcClient;

    @Test
    void webhookCommandIsDeduplicatedQueuedAndDelivered() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String userId = "user-" + suffix;
        String messageId = "msg-" + suffix;
        String dedupeKey = "reply:message.text.received:" + messageId;

        Map<String, Object> payload = textPayload(messageId, userId, userId, "PRIVATE", "Test User", "/homnay");

        webhookService.handle(payload);
        webhookService.handle(payload); // Zalo retry of the same event must be ignored

        Long outboxRows = jdbcClient.sql("select count(*) from outbound_message where dedupe_key = :key")
                .param("key", dedupeKey)
                .query(Long.class)
                .single();
        assertThat(outboxRows).isEqualTo(1);

        Long inboundRows = jdbcClient.sql("select count(*) from inbound_event where event_id = :eventId")
                .param("eventId", "message.text.received:" + messageId)
                .query(Long.class)
                .single();
        assertThat(inboundRows).isEqualTo(1);

        Long userRows = jdbcClient.sql("select count(*) from bot_user where zalo_user_id = :userId")
                .param("userId", userId)
                .query(Long.class)
                .single();
        assertThat(userRows).isEqualTo(1);

        drainOutbox();

        assertThat(outboxRepository.findStatusByDedupeKey(dedupeKey)).contains("SENT");
        assertThat(outboxRepository.findStatusByDedupeKey("welcome:" + userId)).contains("SENT");
        String body = jdbcClient.sql("select body from outbound_message where dedupe_key = :key")
                .param("key", dedupeKey)
                .query(String.class)
                .single();
        assertThat(body).contains("Âm lịch");
    }

    @Test
    void firstPrivateContactSendsWelcomeMenuOnceAndSkipsDuplicateMenuReplies() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String userId = "new-" + suffix;
        String welcomeKey = "welcome:" + userId;

        webhookService.handle(textPayload("hello-" + suffix, userId, userId, "PRIVATE", "New User", "xin chào"));
        webhookService.handle(textPayload("hello2-" + suffix, userId, userId, "PRIVATE", "New User", "/start"));

        Long welcomes = jdbcClient.sql("select count(*) from outbound_message where dedupe_key = :key")
                .param("key", welcomeKey)
                .query(Long.class)
                .single();
        assertThat(welcomes).isEqualTo(1);
        // The first message was plain text: the welcome already carries the menu, so no extra reply.
        assertThat(outboxRepository.findStatusByDedupeKey("reply:message.text.received:hello-" + suffix))
                .isEmpty();

        drainOutbox();

        assertThat(outboxRepository.findStatusByDedupeKey(welcomeKey)).contains("SENT");
        String body = jdbcClient.sql("select body from outbound_message where dedupe_key = :key")
                .param("key", welcomeKey)
                .query(String.class)
                .single();
        assertThat(body).contains("Chào bạn").contains("/homnay").contains("/gio");
    }

    @Test
    void groupFirstContactDoesNotSendWelcome() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String groupId = "zgr-" + suffix;
        String userId = "group-user-" + suffix;

        webhookService.handle(textPayload("g-" + suffix, groupId, userId, "GROUP", "Group User", "/homnay"));

        Long welcomes = jdbcClient.sql("select count(*) from outbound_message where dedupe_key = :key")
                .param("key", "welcome:" + userId)
                .query(Long.class)
                .single();
        assertThat(welcomes).isZero();
        assertThat(outboxRepository.findStatusByDedupeKey("reply:message.text.received:g-" + suffix))
                .contains("PENDING");
        drainOutbox();
    }

    @Test
    void reminderIsEnqueuedTheDayBeforeAndOnTheDayWithoutDuplicates() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String chatId = "gio-" + suffix;
        String userId = "u-" + suffix;

        webhookService.handle(textPayload("m1-" + suffix, chatId, userId, "PRIVATE", "Test User",
                "/gio 1 1 Giỗ Tết " + suffix));
        drainOutbox();

        List<ChatReminder> reminders = reminderRepository.listByChat(chatId);
        assertThat(reminders).hasSize(1);
        long reminderId = reminders.get(0).id();
        String dayBeforeKey = "reminder:" + reminderId + ":DAY_BEFORE:2027-02-06";
        String onDayKey = "reminder:" + reminderId + ":ON_DAY:2027-02-06";

        // 06/02/2027 is Tet 2027 = lunar 1/1/2027.
        assertThat(reminderScheduler.enqueueFor(LocalDate.of(2027, 2, 5))).isGreaterThanOrEqualTo(1);
        assertThat(outboxRepository.findStatusByDedupeKey(dayBeforeKey)).contains("PENDING");
        // A second run for the same day (or an overlap) must not create duplicates.
        assertThat(reminderScheduler.enqueueFor(LocalDate.of(2027, 2, 5))).isZero();

        assertThat(reminderScheduler.enqueueFor(LocalDate.of(2027, 2, 6))).isGreaterThanOrEqualTo(1);
        assertThat(outboxRepository.findStatusByDedupeKey(onDayKey)).contains("PENDING");
        assertThat(reminderScheduler.enqueueFor(LocalDate.of(2027, 2, 6))).isZero();

        drainOutbox();

        assertThat(outboxRepository.findStatusByDedupeKey(dayBeforeKey)).contains("SENT");
        assertThat(outboxRepository.findStatusByDedupeKey(onDayKey)).contains("SENT");
        String body = jdbcClient.sql("select body from outbound_message where dedupe_key = :key")
                .param("key", dayBeforeKey)
                .query(String.class)
                .single();
        assertThat(body).contains("Ngày mai").contains("06/02/2027").contains("Giỗ Tết " + suffix);
    }

    @Test
    void quotaReserveIsAtomicAndRefundable() {
        String monthKey = "2099-12";
        jdbcClient.sql("delete from quota_usage where month_key = :m").param("m", monthKey).update();
        try {
            assertThat(quotaRepository.reserve(monthKey, 2)).isTrue();
            assertThat(quotaRepository.reserve(monthKey, 2)).isTrue();
            assertThat(quotaRepository.reserve(monthKey, 2)).isFalse();
            assertThat(quotaRepository.used(monthKey)).isEqualTo(2);

            quotaRepository.refund(monthKey);
            assertThat(quotaRepository.used(monthKey)).isEqualTo(1);
            assertThat(quotaRepository.reserve(monthKey, 2)).isTrue();
            assertThat(quotaRepository.used(monthKey)).isEqualTo(2);
        } finally {
            jdbcClient.sql("delete from quota_usage where month_key = :m").param("m", monthKey).update();
        }
    }

    private void drainOutbox() {
        for (int i = 0; i < 20; i++) {
            int processed = outboxWorker.processDue();
            if (processed == 0) {
                return;
            }
        }
    }

    private static Map<String, Object> textPayload(String messageId, String chatId, String userId,
                                                   String chatType, String displayName, String text) {
        Map<String, Object> from = new HashMap<>();
        from.put("id", userId);
        from.put("display_name", displayName);
        from.put("is_bot", false);
        Map<String, Object> chat = new HashMap<>();
        chat.put("id", chatId);
        chat.put("chat_type", chatType);
        Map<String, Object> message = new HashMap<>();
        message.put("message_id", messageId);
        message.put("date", 1791900000000L);
        message.put("message_type", "CHAT_TEXT");
        message.put("from", from);
        message.put("chat", chat);
        message.put("text", text);
        Map<String, Object> payload = new HashMap<>();
        payload.put("event_name", "message.text.received");
        payload.put("message", message);
        return payload;
    }
}
