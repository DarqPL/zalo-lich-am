package vn.darqpl.licham.reminder;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.darqpl.licham.lunar.LunarCalendar;
import vn.darqpl.licham.outbox.OutboxRepository;

/**
 * Daily scan that turns lunar death anniversaries (gio) into outbox messages.
 *
 * <p>Runs at 07:00 Vietnam time. For each reminder in a chat it computes the next occurrence from
 * today: if it is today, an "on the day" message is queued; if it is tomorrow, a "day before"
 * reminder is queued. Dedupe keys make repeated or overlapping runs harmless.</p>
 */
@Component
public class ReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReminderScheduler.class);
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String[] WEEKDAYS = {
            "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ Nhật"
    };

    private final ChatReminderRepository reminderRepository;
    private final OutboxRepository outboxRepository;
    private final Clock clock;

    public ReminderScheduler(ChatReminderRepository reminderRepository,
                             OutboxRepository outboxRepository,
                             Clock clock) {
        this.reminderRepository = reminderRepository;
        this.outboxRepository = outboxRepository;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.reminder.cron:0 0 7 * * *}", zone = "${app.timezone:Asia/Ho_Chi_Minh}")
    public void run() {
        enqueueFor(LocalDate.now(clock));
    }

    /**
     * Queues reminders for the given "today". Public so integration tests can pin the date.
     *
     * @return number of outbox messages newly enqueued
     */
    public int enqueueFor(LocalDate today) {
        LocalDate tomorrow = today.plusDays(1);
        List<ChatReminder> reminders = reminderRepository.listAll();
        int enqueued = 0;
        for (ChatReminder reminder : reminders) {
            LocalDate next = LunarCalendar.nextOccurrence(reminder.lunarDay(), reminder.lunarMonth(), today);
            if (next.equals(today)) {
                if (outboxRepository.enqueue(reminder.chatId(), "REMINDER", dedupeKey(reminder, "ON_DAY", next),
                        message(reminder, false, next), clock.instant())) {
                    enqueued++;
                }
            } else if (next.equals(tomorrow)) {
                if (outboxRepository.enqueue(reminder.chatId(), "REMINDER", dedupeKey(reminder, "DAY_BEFORE", next),
                        message(reminder, true, next), clock.instant())) {
                    enqueued++;
                }
            }
        }
        if (enqueued > 0) {
            log.info("Enqueued {} giỗ reminder(s) for {}", enqueued, today);
        }
        return enqueued;
    }

    private static String dedupeKey(ChatReminder reminder, String offset, LocalDate eventDate) {
        return "reminder:" + reminder.id() + ":" + offset + ":" + eventDate;
    }

    private static String message(ChatReminder reminder, boolean dayBefore, LocalDate eventDate) {
        return "🗓️ " + (dayBefore ? "Ngày mai" : "Hôm nay") + " là giỗ\n\n"
                + "\"" + reminder.title() + "\"\n"
                + "mùng " + reminder.lunarDay() + " tháng " + reminder.lunarMonth() + " âm lịch\n"
                + formatDate(eventDate);
    }

    private static String formatDate(LocalDate date) {
        return WEEKDAYS[date.getDayOfWeek().getValue() - 1] + ", " + date.format(DATE_FORMAT);
    }
}
