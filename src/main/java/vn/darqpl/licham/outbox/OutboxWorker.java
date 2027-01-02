package vn.darqpl.licham.outbox;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.darqpl.licham.config.AppProperties;

/**
 * Delivers messages from the outbox to Zalo.
 *
 * <p>Each message is handled in its own transaction: the row is locked with
 * {@code FOR UPDATE SKIP LOCKED}, a unit is reserved in the monthly quota ledger, the Zalo API is
 * called, and the row is marked SENT / retried with backoff / DEAD. Holding the row lock during the
 * HTTP call is acceptable at this scale (single instance, tens of users) and keeps the state
 * machine simple; delivery is at-least-once if the process dies after Zalo accepted a message.</p>
 */
@Component
public class OutboxWorker {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);

    private final OutboxRepository outboxRepository;
    private final QuotaRepository quotaRepository;
    private final MessageSender messageSender;
    private final AppProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public OutboxWorker(OutboxRepository outboxRepository,
                        QuotaRepository quotaRepository,
                        MessageSender messageSender,
                        AppProperties properties,
                        Clock clock,
                        PlatformTransactionManager transactionManager) {
        this.outboxRepository = outboxRepository;
        this.quotaRepository = quotaRepository;
        this.messageSender = messageSender;
        this.properties = properties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:2000}")
    public void poll() {
        processDue();
    }

    /**
     * Processes due messages. Stops at the first temporary failure or when the quota is exhausted,
     * so a Zalo outage does not burn through every message's retry budget in one cycle.
     *
     * @return number of messages handled by this call
     */
    public int processDue() {
        int processed = 0;
        int batchSize = Math.max(1, properties.getOutbox().getBatchSize());
        for (int i = 0; i < batchSize; i++) {
            Boolean keepGoing = transactionTemplate.execute(status -> processOne());
            if (!Boolean.TRUE.equals(keepGoing)) {
                break;
            }
            processed++;
        }
        return processed;
    }

    private boolean processOne() {
        Instant now = clock.instant();
        Optional<OutboxMessage> candidate = outboxRepository.lockNextDue(now);
        if (candidate.isEmpty()) {
            return false;
        }
        OutboxMessage message = candidate.get();
        String monthKey = YearMonth.from(now.atZone(ZoneId.of(properties.getTimezone()))).toString();

        if (!quotaRepository.reserve(monthKey, properties.getQuota().getMonthlyMessageLimit())) {
            log.warn("Monthly message quota exhausted for {} (limit {}); message {} stays PENDING",
                    monthKey, properties.getQuota().getMonthlyMessageLimit(), message.id());
            return false;
        }

        SendResult result = messageSender.sendText(message.chatId(), message.body());
        if (result == null) {
            result = SendResult.failed("sender returned null");
        }
        if (result.ok()) {
            outboxRepository.markSent(message.id(), clock.instant());
            return true;
        }

        quotaRepository.refund(monthKey);
        int attempts = message.attempts() + 1;
        String error = result.error() == null ? "unknown error" : result.error();
        if (attempts >= properties.getOutbox().getMaxAttempts()) {
            outboxRepository.markDead(message.id(), attempts, error);
            log.error("Outbox message {} marked DEAD after {} attempts: {}", message.id(), attempts, error);
            return true;
        }

        Instant nextAttempt = clock.instant().plus(backoff(attempts, result.quotaExceeded(), result.retryAfter()));
        outboxRepository.markRetry(message.id(), attempts, nextAttempt, error);
        log.warn("Outbox message {} failed (attempt {}/{}, quotaExceeded={}): {}; next attempt at {}",
                message.id(), attempts, properties.getOutbox().getMaxAttempts(), result.quotaExceeded(), error, nextAttempt);
        return false;
    }

    static Duration backoff(int attempts, boolean quotaExceeded) {
        return backoff(attempts, quotaExceeded, null);
    }

    static Duration backoff(int attempts, boolean quotaExceeded, Duration retryAfter) {
        Duration delay = switch (attempts) {
            case 1 -> Duration.ofMinutes(1);
            case 2 -> Duration.ofMinutes(5);
            case 3 -> Duration.ofMinutes(15);
            case 4 -> Duration.ofHours(1);
            default -> Duration.ofHours(6);
        };
        if (quotaExceeded && delay.compareTo(Duration.ofHours(1)) < 0) {
            delay = Duration.ofHours(1);
        }
        if (retryAfter != null && retryAfter.compareTo(delay) > 0) {
            delay = retryAfter;
        }
        return delay;
    }
}
