package vn.darqpl.licham.bot;

/**
 * Fields we care about from a Zalo Bot Platform webhook event.
 *
 * <p>See https://docs.zaloplatforms.com/docs/BOT/webhook - {@code message.text.received} carries
 * {@code message.message_id}, {@code message.from}, {@code message.chat} and {@code message.text}.
 */
public record ZaloUpdate(
        String eventName,
        String messageId,
        String chatId,
        String chatType,
        String userId,
        String displayName,
        String text
) {

    public static final String TEXT_EVENT = "message.text.received";

    public boolean isTextMessage() {
        return TEXT_EVENT.equals(eventName);
    }

    public boolean isGroupChat() {
        return "GROUP".equalsIgnoreCase(chatType);
    }

    /** Stable id used to make webhook handling idempotent. */
    public String eventId() {
        return eventName + ":" + messageId;
    }
}
