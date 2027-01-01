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

    static final String MENU_TEXT = """
            📜 LỆNH
            /homnay – Lịch âm hôm nay
            /doi – Đổi ngày dương ↔ âm
            /tet – Đếm ngược Tết
            /gio – Thêm nhắc giỗ
            /danhsach – Xem nhắc giỗ
            /xoa – Xóa nhắc giỗ
            /help – Hướng dẫn
            """.strip();

    static final String HELP_TEXT = """
            🧧 Bot Lịch Âm & Nhắc Giỗ

            %s

            📝 Ví dụ
            /doi 2/9/1945
            /doi am 15/8/2027
            /gio 15 8 Giỗ cụ nội

            🕖 Nhắc giỗ lúc 7:00 sáng
            hôm trước và hôm đó (giờ VN).
            Ngày giỗ tính theo tháng thường;
            tháng thiếu thì nhắc ngày 29.""".formatted(MENU_TEXT);

    static final String HINT_TEXT = "Gõ lệnh bắt đầu bằng dấu /.\n\n" + MENU_TEXT;

    static final String WELCOME_TEXT = "👋 Chào bạn! Mình là Bot Lịch Âm.\n\n"
            + MENU_TEXT + "\n\nVí dụ: /gio 15 8 Giỗ cụ nội";

    private static final String ADD_SYNTAX = """
            Cú pháp:
            /gio 15 8 Giỗ cụ nội
            (ngày âm, tháng âm, tên giỗ)""";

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
            case "/start", "/help", "/batdau", "/trogiup", "/menu", "/lenh" -> HELP_TEXT;
            case "/homnay", "/today" -> today();
            case "/doi", "/convert" -> convert(command.args());
            case "/tet" -> tet();
            case "/gio", "/them" -> addReminder(chatId, userId, command.args());
            case "/danhsach", "/list" -> listReminders(chatId);
            case "/xoa", "/delete" -> deleteReminder(chatId, command.args());
            default -> "Mình chưa hiểu lệnh " + command.name() + ".\n\n" + MENU_TEXT;
        };
    }

    private String today() {
        LocalDate today = LocalDate.now(clock);
        LunarDate lunar = LunarCalendar.solarToLunar(today.getDayOfMonth(), today.getMonthValue(), today.getYear());
        return """
                📅 Hôm nay
                %s

                %s

                %s""".formatted(formatDate(today), lunarBlock(lunar), canChiBlock(today, lunar));
    }

    private String tet() {
        LocalDate today = LocalDate.now(clock);
        LunarCalendar.Tet tet = LunarCalendar.nextTet(today);
        String yearName = CanChi.year(tet.lunarYear());
        if (tet.daysLeft() == 0) {
            return """
                    🧧 Hôm nay là mùng 1 Tết %s
                    %s
                    Chúc mừng năm mới!""".formatted(yearName, formatDate(tet.date()));
        }
        return """
                🧧 Tết %s (%d)
                Mùng 1 tháng Giêng

                📅 %s
                ⏳ còn %d ngày nữa""".formatted(yearName, tet.lunarYear(), formatDate(tet.date()), tet.daysLeft());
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
            return """
                    Cú pháp:
                    /doi 15/8/2026 (dương → âm)
                    /doi am 15/8/2026 (âm → dương)""";
        }
        int day = Integer.parseInt(matcher.group(1));
        int month = Integer.parseInt(matcher.group(2));
        int year = Integer.parseInt(matcher.group(3));

        if (lunarToSolar) {
            LocalDate solar = LunarCalendar.lunarToSolar(day, month, year, false);
            if (solar == null) {
                return """
                        Không đổi được ngày âm %d/%d/%d.
                        Ngày không tồn tại hoặc là tháng nhuận
                        (lệnh chưa hỗ trợ tháng nhuận).""".formatted(day, month, year);
            }
            LunarDate lunar = new LunarDate(day, month, year, false);
            return lunarBlock(lunar)
                    + "\n\n📅 Dương lịch\n" + formatDate(solar)
                    + "\n\n" + canChiBlock(solar, lunar);
        }

        LocalDate solar;
        try {
            solar = LocalDate.of(year, month, day);
        } catch (DateTimeException ex) {
            return "Ngày dương lịch " + input + " không hợp lệ.";
        }
        LunarDate lunar = LunarCalendar.solarToLunar(day, month, year);
        return "📅 Dương lịch\n" + formatDate(solar)
                + "\n\n" + lunarBlock(lunar)
                + "\n\n" + canChiBlock(solar, lunar);
    }

    private String addReminder(String chatId, String userId, String args) {
        if (args.isBlank()) {
            return ADD_SYNTAX;
        }
        String[] parts = args.strip().split("\\s+", 3);
        if (parts.length < 3) {
            return ADD_SYNTAX;
        }
        int day;
        int month;
        try {
            day = Integer.parseInt(parts[0]);
            month = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ex) {
            return "Ngày và tháng phải là số.\nVí dụ: /gio 15 8 Giỗ cụ nội";
        }
        if (day < 1 || day > 30 || month < 1 || month > 12) {
            return "Ngày âm phải từ 1 đến 30,\ntháng âm từ 1 đến 12.";
        }
        String title = parts[2].strip();
        if (title.isEmpty()) {
            return ADD_SYNTAX;
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            return "Tên giỗ tối đa " + MAX_TITLE_LENGTH + " ký tự.";
        }
        boolean added = reminderRepository.add(chatId, title, day, month, userId);
        if (!added) {
            return "Nhắc giỗ \"" + title + "\" (mùng " + day + " tháng " + month + " âm lịch)\nđã có trong cuộc trò chuyện này rồi.";
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate next = LunarCalendar.nextOccurrence(day, month, today);
        long daysLeft = ChronoUnit.DAYS.between(today, next);
        return """
                ✅ Đã lưu nhắc giỗ

                "%s"
                mùng %d tháng %d âm lịch

                📅 Lần tới
                %s (%s)""".formatted(title, day, month, formatDate(next),
                daysLeft == 0 ? "hôm nay" : "còn " + daysLeft + " ngày");
    }

    private String listReminders(String chatId) {
        List<ChatReminder> reminders = reminderRepository.listByChat(chatId);
        if (reminders.isEmpty()) {
            return """
                    Chưa có nhắc giỗ nào.

                    Thêm bằng lệnh:
                    /gio 15 8 Giỗ cụ nội""";
        }
        LocalDate today = LocalDate.now(clock);
        StringBuilder reply = new StringBuilder("📌 Nhắc giỗ\n");
        for (ChatReminder reminder : reminders) {
            LocalDate next = LunarCalendar.nextOccurrence(reminder.lunarDay(), reminder.lunarMonth(), today);
            long daysLeft = ChronoUnit.DAYS.between(today, next);
            reply.append('\n')
                    .append('#').append(reminder.id()).append(" — ").append(reminder.title()).append('\n')
                    .append("mùng ").append(reminder.lunarDay()).append('/').append(reminder.lunarMonth()).append(" âm\n")
                    .append("Lần tới: ").append(next.format(DATE_FORMAT)).append('\n')
                    .append(daysLeft == 0 ? "(hôm nay)" : "(còn " + daysLeft + " ngày)").append('\n');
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
            return """
                    Cú pháp: /xoa
                    /xoa — xóa tất cả
                    /xoa 3 — xóa nhắc giỗ #3""";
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

    private static String lunarBlock(LunarDate lunar) {
        return """
                🌙 Âm lịch
                Ngày %d tháng %d%s
                Năm %s (%d)""".formatted(lunar.day(), lunar.month(), lunar.leap() ? " (nhuận)" : "",
                CanChi.year(lunar.year()), lunar.year());
    }

    private static String canChiBlock(LocalDate solar, LunarDate lunar) {
        return """
                🧭 Can chi
                Ngày %s
                Tháng %s
                Năm %s""".formatted(CanChi.day(solar), CanChi.month(lunar.month(), lunar.year()),
                CanChi.year(lunar.year()));
    }
}
