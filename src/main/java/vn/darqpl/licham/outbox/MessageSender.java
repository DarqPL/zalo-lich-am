package vn.darqpl.licham.outbox;

/**
 * Outbound text channel. The production implementation calls the Zalo Bot API;
 * tests can replace it with a stub.
 */
public interface MessageSender {

    SendResult sendText(String chatId, String text);
}
