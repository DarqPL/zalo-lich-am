package vn.darqpl.licham.reminder;

public record ChatReminder(
        long id,
        String chatId,
        String title,
        int lunarDay,
        int lunarMonth,
        String createdBy
) {
}
