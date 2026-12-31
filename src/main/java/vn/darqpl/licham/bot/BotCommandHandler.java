package vn.darqpl.licham.bot;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import vn.darqpl.licham.lunar.CanChi;
import vn.darqpl.licham.lunar.LunarCalendar;
import vn.darqpl.licham.lunar.LunarDate;
import vn.darqpl.licham.reminder.ChatReminder;
import vn.darqpl.licham.reminder.ChatReminderRepository;

/**
 * Handles one text message from a Zalo chat and returns the reply text.
 * All replies are plain text (Zalo sendMessage accepts 1-2000 characters).
 */
@Component
public class BotCommandHandler {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Pattern DATE_PATTERN = Pattern.compile("^(\\d{1,2})/(\\d{1,2})/(\\d{4})$");
    private static final Pattern LUNAR_PREFIX = Pattern.compile("^am\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final String[] WEEKDAYS = {
            "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ Nhật"
    };

    private static final int MAX_TITLE_LENGTH = 100;

    static final String HELP_TEXT = """
            🧧 Bot Lịch Âm & Nhắc Giỗ

            Các lệnh:
            /homnay — âm lịch hôm nay (ngày, tháng, năm, can chi)
            /doi 15/8/2026 — đổi ngày dương lịch sang âm lịch
            /doi am 15/8/2026 — đổi ngày âm lịch sang dương lịch
            /tet — đếm ngược tới Tết Nguyên đán
            /gio 15 8 Giỗ cụ nội — lưu nhắc giỗ (ngày tháng âm + tên)
            /danhsach — xem các nhắc giỗ đã lưu
            /xoa — xóa tất cả nhắc giỗ trong cuộc trò chuyện này
            /xoa 3 — xóa nhắc giỗ số 3
            /help — xem hướng dẫn này

            Mỗi dịp giỗ, bot nhắc vào 7:00 sáng hôm trước và 7:00 sáng hôm đó (giờ Việt Nam).
            Ngày giỗ tính theo tháng thường (không tính tháng nhuận); tháng thiếu thì nhắc ngày 29.
            """.strip();

    private static final String HINT_TEXT = "Mình hiểu các lệnh bắt đầu bằng dấu /.\nGõ /help để xem hướng dẫn.";

    private final ChatReminderRepository reminderRepository;
    private final Clock clock;

    public BotCommandHandler(ChatReminderRepository reminderRepository, Clock clock) {
        this.reminderRepository = reminderRepository;
        this.clock = clock;
    }

    public String handle(String chatId, String userId, String rawText) {
        Optional<CommandParser.ParsedCommand> parsed = CommandParser.parse(rawText);
        if (parsed.isEmpty()) {
            return HINT_TEXT;
        }
        CommandParser.ParsedCommand command = parsed.get();
        return switch (command.name()) {
            case "/start", "/help", "/batdau", "/trogiup" -> HELP_TEXT;
            case "/homnay", "/today" -> today();
            case "/doi", "/convert" -> convert(command.args());
            case "/tet" -> tet();
            case "/gio", "/them" -> addReminder(chatId, userId, command.args());
            case "/danhsach", "/list" -> listReminders(chatId);
            case "/xoa", "/delete" -> deleteReminder(chatId, command.args());
            default -> "Mình chưa hiểu lệnh " + command.name() + ".\nGõ /help để xem hướng dẫn.";
        };
    }

    private String today() {
        LocalDate today = LocalDate.now(clock);
        LunarDate lunar = LunarCalendar.solarToLunar(today.getDayOfMonth(), today.getMonthValue(), today.getYear());
        return """
                📅 Hôm nay: %s
                🌙 Âm lịch: %s
                🧭 %s""".formatted(formatDate(today), describeLunar(lunar), canChiLine(today, lunar));
    }

    private String tet() {
        LocalDate today = LocalDate.now(clock);
        LunarCalendar.Tet tet = LunarCalendar.nextTet(today);
        String yearName = CanChi.year(tet.lunarYear());
        if (tet.daysLeft() == 0) {
            return "🧧 Hôm nay là mùng 1 Tết " + yearName + " (" + tet.date().format(DATE_FORMAT) + "). Chúc mừng năm mới!";
        }
        return "🧧 Tết " + yearName + " (mùng 1 tháng Giêng, năm âm lịch " + tet.lunarYear() + ") là ngày "
                + formatDate(tet.date()) + " — còn " + tet.daysLeft() + " ngày nữa.";
    }

    private String convert(String args) {
        String input = args.strip();
        boolean lunarToSolar = false;
        Matcher prefix = LUNAR_PREFIX.matcher(input);
        if (prefix.matches()) {
            lunarToSolar = true;
            input = prefix.group(1).strip();
        }
        Matcher matcher = DATE_PATTERN.matcher(input);
        if (!matcher.matches()) {
            return "Cú pháp: /doi 15/8/2026 (dương → âm) hoặc /doi am 15/8/2026 (âm → dương).";
        }
        int day = Integer.parseInt(matcher.group(1));
        int month = Integer.parseInt(matcher.group(2));
        int year = Integer.parseInt(matcher.group(3));

        if (lunarToSolar) {
            LocalDate solar = LunarCalendar.lunarToSolar(day, month, year, false);
            if (solar == null) {
                return "Không đổi được ngày âm " + day + "/" + month + "/" + year
                        + ": ngày không tồn tại trong năm đó (hoặc là tháng nhuận — lệnh chưa hỗ trợ tháng nhuận).";
            }
            LunarDate lunar = new LunarDate(day, month, year, false);
            return "🌙 Âm lịch: " + describeLunar(lunar)
                    + "\n📅 Dương lịch: " + formatDate(solar)
                    + "\n🧭 " + canChiLine(solar, lunar);
        }

        LocalDate solar;
        try {
            solar = LocalDate.of(year, month, day);
        } catch (DateTimeException ex) {
            return "Ngày dương lịch " + input + " không hợp lệ.";
        }
        LunarDate lunar = LunarCalendar.solarToLunar(day, month, year);
        return "📅 Dương lịch: " + formatDate(solar)
                + "\n🌙 Âm lịch: " + describeLunar(lunar)
                + "\n🧭 " + canChiLine(solar, lunar);
    }

    private String addReminder(String chatId, String userId, String args) {
        if (args.isBlank()) {
            return "Cú pháp: /gio <ngày> <tháng> <tên>, ví dụ: /gio 15 8 Giỗ cụ nội";
        }
        String[] parts = args.strip().split("\\s+", 3);
        if (parts.length < 3) {
            return "Cú pháp: /gio <ngày> <tháng> <tên>, ví dụ: /gio 15 8 Giỗ cụ nội";
        }
        int day;
        int month;
        try {
            day = Integer.parseInt(parts[0]);
            month = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ex) {
            return "Ngày và tháng phải là số. Ví dụ: /gio 15 8 Giỗ cụ nội";
        }
        if (day < 1 || day > 30 || month < 1 || month > 12) {
            return "Ngày âm phải từ 1 đến 30, tháng âm từ 1 đến 12.";
        }
        String title = parts[2].strip();
        if (title.isEmpty()) {
            return "Cú pháp: /gio <ngày> <tháng> <tên>, ví dụ: /gio 15 8 Giỗ cụ nội";
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            return "Tên giỗ tối đa " + MAX_TITLE_LENGTH + " ký tự.";
        }
        boolean added = reminderRepository.add(chatId, title, day, month, userId);
        if (!added) {
            return "Nhắc giỗ \"" + title + "\" (mùng " + day + " tháng " + month + " âm lịch) đã có trong cuộc trò chuyện này rồi.";
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate next = LunarCalendar.nextOccurrence(day, month, today);
        long daysLeft = ChronoUnit.DAYS.between(today, next);
        return "✅ Đã lưu: \"" + title + "\" — mùng " + day + " tháng " + month + " âm lịch.\n"
                + "📅 Lần tới: " + formatDate(next) + " (" + (daysLeft == 0 ? "hôm nay" : "còn " + daysLeft + " ngày") + ").";
    }

    private String listReminders(String chatId) {
        List<ChatReminder> reminders = reminderRepository.listByChat(chatId);
        if (reminders.isEmpty()) {
            return "Chưa có nhắc giỗ nào trong cuộc trò chuyện này.\nThêm bằng lệnh: /gio 15 8 Giỗ cụ nội";
        }
        LocalDate today = LocalDate.now(clock);
        StringBuilder reply = new StringBuilder("📌 Nhắc giỗ trong cuộc trò chuyện này:\n");
        for (ChatReminder reminder : reminders) {
            LocalDate next = LunarCalendar.nextOccurrence(reminder.lunarDay(), reminder.lunarMonth(), today);
            long daysLeft = ChronoUnit.DAYS.between(today, next);
            reply.append('#').append(reminder.id()).append(" — ")
                    .append(reminder.title())
                    .append(" (mùng ").append(reminder.lunarDay()).append('/').append(reminder.lunarMonth()).append(" âm)")
                    .append(" — lần tới: ").append(next.format(DATE_FORMAT))
                    .append(daysLeft == 0 ? " (hôm nay)" : " (còn " + daysLeft + " ngày)")
                    .append('\n');
        }
        return reply.toString().strip();
    }

    private String deleteReminder(String chatId, String args) {
        if (args.isBlank()) {
            int deleted = reminderRepository.deleteAllByChat(chatId);
            return deleted == 0
                    ? "Không có nhắc giỗ nào để xóa."
                    : "🗑️ Đã xóa " + deleted + " nhắc giỗ trong cuộc trò chuyện này.";
        }
        long id;
        try {
            id = Long.parseLong(args.strip());
        } catch (NumberFormatException ex) {
            return "Cú pháp: /xoa (xóa tất cả) hoặc /xoa <số thứ tự>, ví dụ: /xoa 3";
        }
        Optional<ChatReminder> found = reminderRepository.listByChat(chatId).stream()
                .filter(reminder -> reminder.id() == id)
                .findFirst();
        if (found.isEmpty()) {
            return "Không tìm thấy nhắc giỗ #" + id + " trong cuộc trò chuyện này.";
        }
        reminderRepository.deleteByIdAndChat(id, chatId);
        return "🗑️ Đã xóa nhắc giỗ #" + id + " (" + found.get().title() + ").";
    }

    private static String formatDate(LocalDate date) {
        String weekday = WEEKDAYS[date.getDayOfWeek().getValue() - 1];
        return weekday + ", " + date.format(DATE_FORMAT);
    }

    private static String describeLunar(LunarDate lunar) {
        return "ngày " + lunar.day() + " tháng " + lunar.month() + (lunar.leap() ? " (nhuận)" : "")
                + " năm " + CanChi.year(lunar.year()) + " (" + lunar.year() + ")";
    }

    private static String canChiLine(LocalDate solar, LunarDate lunar) {
        return "Ngày " + CanChi.day(solar)
                + " · Tháng " + CanChi.month(lunar.month(), lunar.year())
                + " · Năm " + CanChi.year(lunar.year());
    }
}
