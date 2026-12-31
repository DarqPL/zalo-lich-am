package vn.darqpl.licham.bot;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.darqpl.licham.outbox.OutboxRepository;
import vn.darqpl.licham.user.BotUserRepository;
import vn.darqpl.licham.webhook.InboundEventRepository;

/**
 * Processes a Zalo webhook event inside one database transaction:
 * dedupe the event -> remember the user -> compute the reply -> enqueue the reply in the outbox.
 *
 * <p>Nothing is sent to Zalo here, so the webhook can return 200 immediately. If anything throws,
 * the transaction rolls back (including the dedupe row) and Zalo's retry is processed normally.</p>
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final InboundEventRepository inboundEventRepository;
    private final BotUserRepository botUserRepository;
    private final OutboxRepository outboxRepository;
    private final BotCommandHandler commandHandler;
    private final Clock clock;

    public WebhookService(InboundEventRepository inboundEventRepository,
                          BotUserRepository botUserRepository,
                          OutboxRepository outboxRepository,
                          BotCommandHandler commandHandler,
                          Clock clock) {
        this.inboundEventRepository = inboundEventRepository;
        this.botUserRepository = botUserRepository;
        this.outboxRepository = outboxRepository;
        this.commandHandler = commandHandler;
        this.clock = clock;
    }

    @Transactional
    public void handle(Map<String, Object> payload) {
        Optional<ZaloUpdate> parsed = ZaloUpdateParser.parse(payload);
        if (parsed.isEmpty()) {
            log.debug("Ignoring webhook payload without a supported message");
            return;
        }
        ZaloUpdate update = parsed.get();
        if (!inboundEventRepository.tryInsert(update.eventId(), update.chatId(), update.eventName())) {
            log.info("Duplicate webhook event ignored: {}", update.eventId());
            return;
        }
        botUserRepository.touch(update.userId(), update.displayName());

        if (!update.isTextMessage() || update.text() == null) {
            log.info("Ignoring non-text event {} in chat {}", update.eventName(), update.chatId());
            return;
        }

        String reply = commandHandler.handle(update.chatId(), update.userId(), update.text());
        outboxRepository.enqueue(
                update.chatId(),
                "COMMAND_REPLY",
                "reply:" + update.eventId(),
                reply,
                clock.instant());
    }
}
