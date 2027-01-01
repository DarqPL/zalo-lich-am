package vn.darqpl.licham.bot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.darqpl.licham.reminder.ChatReminder;
import vn.darqpl.licham.reminder.ChatReminderRepository;

class BotCommandHandlerTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    /** 09:00 ICT on 31/12/2026. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-31T02:00:00Z"), ZONE);
    private static final String CHAT = "chat-1";
    private static final String USER = "user-1";

    private ChatReminderRepository reminders;
    private BotCommandHandler handler;

    @BeforeEach
    void setUp() {
        reminders = mock(ChatReminderRepository.class);
        handler = new BotCommandHandler(reminders, CLOCK);
    }

    @Test
    void homnayShowsLunarDateAndCanChi() {
        String reply = handler.handle(CHAT, USER, "/homnay");

        assertThat(reply)
                .contains("Thứ Năm, 31/12/2026")
                .contains("Ngày 23 tháng 11")
                .contains("Năm Bính Ngọ (2026)")
                .contains("Ngày Kỷ Mão")
                .contains("Tháng Canh Tý");
    }

    @Test
    void homnayWorksWhenBotIsMentionedInAGroup() {
        String reply = handler.handle("zgr-group", USER, "@Bot Lịch Âm Nhà Mình /homnay");

        assertThat(reply).contains("Thứ Năm, 31/12/2026");
    }

    @Test
    void tetCountsDownToNextLunarNewYear() {
        String reply = handler.handle(CHAT, USER, "/tet");

        assertThat(reply)
                .contains("Tết Đinh Mùi")
                .contains("Thứ Bảy, 06/02/2027")
                .contains("còn 37 ngày nữa");
    }

    @Test
    void doiConvertsSolarToLunar() {
        String reply = handler.handle(CHAT, USER, "/doi 2/9/1945");

        assertThat(reply)
                .contains("Chủ Nhật, 02/09/1945")
                .contains("Ngày 26 tháng 7")
                .contains("Năm Ất Dậu (1945)")
                .contains("Ngày Giáp Tuất")
                .contains("Tháng Giáp Thân");
    }

    @Test
    void doiConvertsLunarToSolar() {
        String reply = handler.handle(CHAT, USER, "/doi am 15/8/2027");

        assertThat(reply)
                .contains("Ngày 15 tháng 8")
                .contains("Năm Đinh Mùi (2027)")
                .contains("Thứ Tư, 15/09/2027");
    }

    @Test
    void doiRejectsInvalidInput() {
        assertThat(handler.handle(CHAT, USER, "/doi 31/2/2026")).contains("không hợp lệ");
        assertThat(handler.handle(CHAT, USER, "/doi am 30/2/2026")).contains("Không đổi được");
        assertThat(handler.handle(CHAT, USER, "/doi abc")).contains("Cú pháp");
    }

    @Test
    void gioSavesReminderAndShowsNextOccurrence() {
        when(reminders.add(CHAT, "Giỗ cụ nội", 15, 8, USER)).thenReturn(true);

        String reply = handler.handle(CHAT, USER, "/gio 15 8 Giỗ cụ nội");

        assertThat(reply)
                .contains("Đã lưu")
                .contains("Giỗ cụ nội")
                .contains("mùng 15 tháng 8 âm lịch")
                .contains("Thứ Tư, 15/09/2027");
        verify(reminders).add(CHAT, "Giỗ cụ nội", 15, 8, USER);
    }

    @Test
    void gioReportsDuplicates() {
        when(reminders.add(CHAT, "Giỗ cụ nội", 15, 8, USER)).thenReturn(false);

        String reply = handler.handle(CHAT, USER, "/gio 15 8 Giỗ cụ nội");

        assertThat(reply).contains("đã có");
    }

    @Test
    void gioValidatesInput() {
        assertThat(handler.handle(CHAT, USER, "/gio")).contains("Cú pháp");
        assertThat(handler.handle(CHAT, USER, "/gio 15 8")).contains("Cú pháp");
        assertThat(handler.handle(CHAT, USER, "/gio a b Giỗ")).contains("phải là số");
        assertThat(handler.handle(CHAT, USER, "/gio 31 8 Giỗ")).contains("1 đến 30");
        assertThat(handler.handle(CHAT, USER, "/gio 15 13 Giỗ")).contains("1 đến 12");
        assertThat(handler.handle(CHAT, USER, "/gio 15 8 " + "x".repeat(101))).contains("tối đa 100");
        verify(reminders, never()).add(anyString(), anyString(), anyInt(), anyInt(), anyString());
    }

    @Test
    void danhsachListsRemindersWithNextOccurrence() {
        when(reminders.listByChat(CHAT)).thenReturn(List.of(
                new ChatReminder(1, CHAT, "Giỗ cụ nội", 15, 8, USER),
                new ChatReminder(2, CHAT, "Giỗ ông", 1, 1, USER)));

        String reply = handler.handle(CHAT, USER, "/danhsach");

        assertThat(reply)
                .contains("#1 — Giỗ cụ nội")
                .contains("mùng 15/8 âm")
                .contains("15/09/2027")
                .contains("#2 — Giỗ ông")
                .contains("mùng 1/1 âm")
                .contains("06/02/2027");
    }

    @Test
    void danhsachWhenEmpty() {
        when(reminders.listByChat(CHAT)).thenReturn(List.of());

        assertThat(handler.handle(CHAT, USER, "/danhsach")).contains("Chưa có nhắc giỗ nào");
    }

    @Test
    void xoaDeletesOneReminder() {
        when(reminders.listByChat(CHAT)).thenReturn(List.of(new ChatReminder(7, CHAT, "Giỗ cụ nội", 15, 8, USER)));

        String reply = handler.handle(CHAT, USER, "/xoa 7");

        assertThat(reply).contains("Đã xóa nhắc giỗ #7").contains("Giỗ cụ nội");
        verify(reminders).deleteByIdAndChat(7L, CHAT);
    }

    @Test
    void xoaReportsMissingReminder() {
        when(reminders.listByChat(CHAT)).thenReturn(List.of());

        String reply = handler.handle(CHAT, USER, "/xoa 9");

        assertThat(reply).contains("Không tìm thấy nhắc giỗ #9");
        verify(reminders, never()).deleteByIdAndChat(anyLong(), anyString());
    }

    @Test
    void xoaWithoutArgumentsDeletesAllInChat() {
        when(reminders.deleteAllByChat(CHAT)).thenReturn(3);

        assertThat(handler.handle(CHAT, USER, "/xoa")).contains("Đã xóa 3 nhắc giỗ");

        when(reminders.deleteAllByChat(CHAT)).thenReturn(0);
        assertThat(handler.handle(CHAT, USER, "/xoa")).contains("Không có nhắc giỗ nào để xóa");
    }

    @Test
    void helpAndFallbacks() {
        assertThat(handler.handle(CHAT, USER, "/help")).contains("/gio 15 8 Giỗ cụ nội");
        assertThat(handler.handle(CHAT, USER, "/start")).contains("/homnay");
        assertThat(handler.handle(CHAT, USER, "/menu")).contains("/homnay");
        assertThat(handler.handle(CHAT, USER, "/lenh")).contains("/homnay");
        assertThat(handler.handle(CHAT, USER, "/xyz"))
                .contains("chưa hiểu lệnh /xyz")
                .contains("/homnay");
        assertThat(handler.handle(CHAT, USER, "xin chào"))
                .contains("bắt đầu bằng dấu /")
                .contains("/homnay");
        assertThat(handler.handle(CHAT, USER, "/xoa abc")).contains("Cú pháp: /xoa");
    }

    @Test
    void helpLinesStayShortForMobile() {
        assertThat(BotCommandHandler.HELP_TEXT.lines().mapToInt(String::length).max().orElse(0))
                .isLessThanOrEqualTo(40);
        assertThat(BotCommandHandler.WELCOME_TEXT.lines().mapToInt(String::length).max().orElse(0))
                .isLessThanOrEqualTo(40);
    }
}
