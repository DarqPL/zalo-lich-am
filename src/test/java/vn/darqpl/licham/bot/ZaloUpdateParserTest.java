package vn.darqpl.licham.bot;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ZaloUpdateParserTest {

    @Test
    void parsesPrivateTextMessage() {
        Map<String, Object> payload = textPayload("msg-1", "user-1", "user-1", "PRIVATE", "Ted", "Xin chào");

        ZaloUpdate update = ZaloUpdateParser.parse(payload).orElseThrow();

        assertThat(update.eventName()).isEqualTo("message.text.received");
        assertThat(update.messageId()).isEqualTo("msg-1");
        assertThat(update.chatId()).isEqualTo("user-1");
        assertThat(update.userId()).isEqualTo("user-1");
        assertThat(update.chatType()).isEqualTo("PRIVATE");
        assertThat(update.displayName()).isEqualTo("Ted");
        assertThat(update.text()).isEqualTo("Xin chào");
        assertThat(update.isTextMessage()).isTrue();
        assertThat(update.isGroupChat()).isFalse();
        assertThat(update.eventId()).isEqualTo("message.text.received:msg-1");
    }

    @Test
    void parsesGroupMessageAndKeepsGroupChatId() {
        Map<String, Object> payload = textPayload("msg-2", "zgr-abc", "user-9", "GROUP", "An", "@Bot Lịch Âm /homnay");

        ZaloUpdate update = ZaloUpdateParser.parse(payload).orElseThrow();

        assertThat(update.chatId()).isEqualTo("zgr-abc");
        assertThat(update.userId()).isEqualTo("user-9");
        assertThat(update.isGroupChat()).isTrue();
    }

    @Test
    void parsesNonTextEventWithoutText() {
        Map<String, Object> message = new HashMap<>();
        message.put("message_id", "msg-3");
        message.put("from", Map.of("id", "user-1"));
        message.put("chat", Map.of("id", "user-1", "chat_type", "PRIVATE"));
        Map<String, Object> payload = Map.of("event_name", "message.image.received", "message", message);

        ZaloUpdate update = ZaloUpdateParser.parse(payload).orElseThrow();

        assertThat(update.isTextMessage()).isFalse();
        assertThat(update.text()).isNull();
        assertThat(update.displayName()).isNull();
    }

    @Test
    void convertsNumericIdsToStrings() {
        Map<String, Object> from = Map.of("id", 12345L, "display_name", "So");
        Map<String, Object> chat = Map.of("id", 67890L, "chat_type", "PRIVATE");
        Map<String, Object> message = Map.of("message_id", 111L, "from", from, "chat", chat, "text", "/help");
        Map<String, Object> payload = Map.of("event_name", "message.text.received", "message", message);

        ZaloUpdate update = ZaloUpdateParser.parse(payload).orElseThrow();

        assertThat(update.messageId()).isEqualTo("111");
        assertThat(update.chatId()).isEqualTo("67890");
        assertThat(update.userId()).isEqualTo("12345");
    }

    @Test
    void unwrapsGetUpdatesEnvelope() {
        Map<String, Object> event = textPayload("msg-4", "user-1", "user-1", "PRIVATE", "Ted", "/homnay");
        Map<String, Object> envelope = Map.of("ok", true, "result", event);

        ZaloUpdate update = ZaloUpdateParser.parse(envelope).orElseThrow();

        assertThat(update.messageId()).isEqualTo("msg-4");
    }

    @Test
    void ignoresIncompletePayloads() {
        assertThat(ZaloUpdateParser.parse(null)).isEmpty();
        assertThat(ZaloUpdateParser.parse(Map.of())).isEmpty();
        assertThat(ZaloUpdateParser.parse(Map.of("event_name", "message.text.received"))).isEmpty();
        // message without message_id cannot be deduplicated
        Map<String, Object> message = Map.of(
                "from", Map.of("id", "u"),
                "chat", Map.of("id", "c", "chat_type", "PRIVATE"),
                "text", "/homnay");
        assertThat(ZaloUpdateParser.parse(Map.of("event_name", "message.text.received", "message", message))).isEmpty();
    }

    static Map<String, Object> textPayload(String messageId, String chatId, String userId, String chatType,
                                           String displayName, String text) {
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
