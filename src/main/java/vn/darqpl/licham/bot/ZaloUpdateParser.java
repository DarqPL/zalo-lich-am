package vn.darqpl.licham.bot;

import java.util.Map;
import java.util.Optional;

/**
 * Defensive parser for Zalo Bot Platform webhook payloads.
 *
 * <p>Zalo sends JSON objects; Spring deserializes them into maps, so this class avoids any direct
 * dependency on a JSON library and tolerates missing or oddly typed fields.</p>
 */
public final class ZaloUpdateParser {

    private ZaloUpdateParser() {
    }

    public static Optional<ZaloUpdate> parse(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return Optional.empty();
        }
        // getUpdates wraps the event in {"ok":true,"result":{...}}; webhooks send the event directly.
        Map<String, Object> root = payload;
        if (!payload.containsKey("event_name") && payload.get("result") instanceof Map<?, ?> result) {
            root = asMap(result);
        }
        String eventName = scalar(root.get("event_name"));
        Map<String, Object> message = asMap(root.get("message"));
        if (eventName == null || message == null) {
            return Optional.empty();
        }
        Map<String, Object> chat = asMap(message.get("chat"));
        Map<String, Object> from = asMap(message.get("from"));
        String messageId = scalar(message.get("message_id"));
        String chatId = chat == null ? null : scalar(chat.get("id"));
        String userId = from == null ? null : scalar(from.get("id"));
        if (messageId == null || chatId == null || userId == null) {
            return Optional.empty();
        }
        String chatType = chat == null ? "PRIVATE" : defaultString(scalar(chat.get("chat_type")), "PRIVATE");
        String displayName = from == null ? null : scalar(from.get("display_name"));
        String text = scalar(message.get("text"));
        return Optional.of(new ZaloUpdate(eventName, messageId, chatId, chatType, userId, displayName, text));
    }

    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> cast = (Map<String, Object>) map;
            return cast;
        }
        return null;
    }

    private static String scalar(Object value) {
        if (value == null || value instanceof Map<?, ?> || value instanceof Iterable<?>) {
            return null;
        }
        String text = String.valueOf(value).strip();
        return text.isEmpty() ? null : text;
    }

    private static String defaultString(String value, String fallback) {
        return value == null ? fallback : value;
    }
}
