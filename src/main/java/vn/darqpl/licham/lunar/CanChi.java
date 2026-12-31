package vn.darqpl.licham.lunar;

import java.time.LocalDate;

/**
 * Can Chi (sexagenary cycle) labels for years, months and days.
 */
public final class CanChi {

    private static final String[] CAN = {
            "Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý"
    };

    private static final String[] CHI = {
            "Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi"
    };

    private CanChi() {
    }

    public static String year(int lunarYear) {
        return CAN[Math.floorMod(lunarYear + 6, 10)] + " " + CHI[Math.floorMod(lunarYear + 8, 12)];
    }

    /**
     * Month Can Chi. Leap months share the label of the regular month with the same number.
     */
    public static String month(int lunarMonth, int lunarYear) {
        int yearCan = Math.floorMod(lunarYear + 6, 10);
        int can = Math.floorMod(2 * yearCan + lunarMonth + 1, 10);
        int chi = Math.floorMod(lunarMonth + 1, 12);
        return CAN[can] + " " + CHI[chi];
    }

    /**
     * Day Can Chi, counted continuously from the Julian Day Number (independent of timezone).
     */
    public static String day(LocalDate solarDate) {
        int jd = LunarCalendar.jdFromDate(solarDate.getDayOfMonth(), solarDate.getMonthValue(), solarDate.getYear());
        return CAN[Math.floorMod(jd + 9, 10)] + " " + CHI[Math.floorMod(jd + 1, 12)];
    }
}
