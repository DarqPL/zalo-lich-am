package vn.darqpl.licham.outbox;

public record OutboxMessage(
        long id,
        String chatId,
        String kind,
        String dedupeKey,
        String body,
        int attempts
) {
}
