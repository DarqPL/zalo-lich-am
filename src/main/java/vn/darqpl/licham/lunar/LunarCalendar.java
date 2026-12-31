package vn.darqpl.licham.lunar;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Vietnamese lunar calendar conversion (UTC+7), based on the well-known algorithm by Ho Ngoc Duc,
 * which itself follows Jean Meeus' "Astronomical Algorithms".
 *
 * <p>All calculations use UTC+7 (Vietnam) as the calendar timezone. The astronomical formulas are
 * accurate enough for the practical range of years around the present; unit tests pin Tet dates
 * across 2020-2030 and a full solar -> lunar -> solar round trip for 2000-2035.</p>
 */
public final class LunarCalendar {

    /** Vietnam has no DST and has been UTC+7 for the whole modern calendar range. */
    public static final double VN_TIMEZONE = 7.0;

    private static final double PI = Math.PI;
    private static final double SYNODIC_MONTH = 29.530588853;
    private static final double NEW_MOON_EPOCH = 2415021.076998695;

    private LunarCalendar() {
    }

    /** Next Lunar New Year (Tet) relative to a solar date. */
    public record Tet(LocalDate date, int lunarYear, long daysLeft) {
    }

    // ---------------------------------------------------------------- public API

    public static LunarDate solarToLunar(int day, int month, int year) {
        int dayNumber = jdFromDate(day, month, year);
        int k = (int) Math.floor((dayNumber - NEW_MOON_EPOCH) / SYNODIC_MONTH);
        int monthStart = getNewMoonDay(k + 1, VN_TIMEZONE);
        if (monthStart > dayNumber) {
            monthStart = getNewMoonDay(k, VN_TIMEZONE);
        }

        int a11 = getLunarMonth11(year, VN_TIMEZONE);
        int b11 = a11;
        int lunarYear;
        if (a11 >= monthStart) {
            lunarYear = year;
            a11 = getLunarMonth11(year - 1, VN_TIMEZONE);
        } else {
            lunarYear = year + 1;
            b11 = getLunarMonth11(year + 1, VN_TIMEZONE);
        }

        int lunarDay = dayNumber - monthStart + 1;
        int diff = (monthStart - a11) / 29;
        boolean leap = false;
        int lunarMonth = diff + 11;
        if (b11 - a11 > 365) {
            int leapMonthDiff = getLeapMonthOffset(a11, VN_TIMEZONE);
            if (diff >= leapMonthDiff) {
                lunarMonth = diff + 10;
                if (diff == leapMonthDiff) {
                    leap = true;
                }
            }
        }
        if (lunarMonth > 12) {
            lunarMonth -= 12;
        }
        if (lunarMonth >= 11 && diff < 4) {
            lunarYear -= 1;
        }
        return new LunarDate(lunarDay, lunarMonth, lunarYear, leap);
    }

    /**
     * Converts a lunar date to a solar date, or returns {@code null} when the date does not exist
     * (for example day 30 of a 29-day month, or a leap month that year does not have).
     */
    public static LocalDate lunarToSolar(int day, int month, int year, boolean leap) {
        if (day < 1 || day > 30 || month < 1 || month > 12 || year < 1800 || year > 2199) {
            return null;
        }
        int[] raw = convertLunar2SolarRaw(day, month, year, leap);
        if (raw[0] == 0) {
            return null;
        }
        LocalDate date;
        try {
            date = LocalDate.of(raw[2], raw[1], raw[0]);
        } catch (RuntimeException ex) {
            return null;
        }
        LunarDate check = solarToLunar(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
        if (check.day() != day || check.month() != month || check.year() != year || check.leap() != leap) {
            return null;
        }
        return date;
    }

    public static LocalDate lunarToSolar(int day, int month, int year) {
        return lunarToSolar(day, month, year, false);
    }

    /**
     * Next occurrence of a lunar day/month on or after {@code from}, always in the regular
     * (non-leap) month. If the requested day is 30 but that month only has 29 days in a given year,
     * the last day of the month (29) is used - the usual Vietnamese family practice.
     */
    public static LocalDate nextOccurrence(int lunarDay, int lunarMonth, LocalDate from) {
        Objects.requireNonNull(from, "from");
        if (lunarDay < 1 || lunarDay > 30 || lunarMonth < 1 || lunarMonth > 12) {
            throw new IllegalArgumentException("Invalid lunar date: " + lunarDay + "/" + lunarMonth);
        }
        int startYear = solarToLunar(from.getDayOfMonth(), from.getMonthValue(), from.getYear()).year();
        for (int year = startYear; year <= startYear + 2; year++) {
            LocalDate candidate = resolveOccurrence(lunarDay, lunarMonth, year);
            if (candidate != null && !candidate.isBefore(from)) {
                return candidate;
            }
        }
        throw new IllegalStateException("No occurrence found for lunar " + lunarDay + "/" + lunarMonth + " from " + from);
    }

    /**
     * The next Tet (mung 1 thang Gieng) on or after {@code from}.
     */
    public static Tet nextTet(LocalDate from) {
        Objects.requireNonNull(from, "from");
        int lunarYear = solarToLunar(from.getDayOfMonth(), from.getMonthValue(), from.getYear()).year();
        LocalDate tet = lunarToSolar(1, 1, lunarYear, false);
        if (tet == null) {
            throw new IllegalStateException("Could not resolve Tet for lunar year " + lunarYear);
        }
        if (tet.isBefore(from)) {
            lunarYear++;
            tet = lunarToSolar(1, 1, lunarYear, false);
            if (tet == null) {
                throw new IllegalStateException("Could not resolve Tet for lunar year " + lunarYear);
            }
        }
        return new Tet(tet, lunarYear, ChronoUnit.DAYS.between(from, tet));
    }

    /** Julian Day Number for a Gregorian calendar date (proleptic). */
    public static int jdFromDate(int day, int month, int year) {
        int a = (14 - month) / 12;
        int y = year + 4800 - a;
        int m = month + 12 * a - 3;
        int jd = day + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045;
        if (jd < 2299161) {
            jd = day + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083;
        }
        return jd;
    }

    // ---------------------------------------------------------------- internals (package-private for tests)

    private static LocalDate resolveOccurrence(int lunarDay, int lunarMonth, int lunarYear) {
        LocalDate date = lunarToSolar(lunarDay, lunarMonth, lunarYear, false);
        if (date == null && lunarDay == 30) {
            date = lunarToSolar(29, lunarMonth, lunarYear, false);
        }
        return date;
    }

    private static int[] convertLunar2SolarRaw(int lunarDay, int lunarMonth, int lunarYear, boolean lunarLeap) {
        int a11;
        int b11;
        if (lunarMonth < 11) {
            a11 = getLunarMonth11(lunarYear - 1, VN_TIMEZONE);
            b11 = getLunarMonth11(lunarYear, VN_TIMEZONE);
        } else {
            a11 = getLunarMonth11(lunarYear, VN_TIMEZONE);
            b11 = getLunarMonth11(lunarYear + 1, VN_TIMEZONE);
        }
        int off = lunarMonth - 11;
        if (off < 0) {
            off += 12;
        }
        if (b11 - a11 > 365) {
            int leapOff = getLeapMonthOffset(a11, VN_TIMEZONE);
            int leapMonth = leapOff - 2;
            if (leapMonth < 0) {
                leapMonth += 12;
            }
            if (lunarLeap && lunarMonth != leapMonth) {
                return new int[]{0, 0, 0};
            } else if (lunarLeap || off >= leapOff) {
                off += 1;
            }
        }
        int k = (int) Math.floor(0.5 + (a11 - NEW_MOON_EPOCH) / SYNODIC_MONTH);
        int monthStart = getNewMoonDay(k + off, VN_TIMEZONE);
        return jdToDate(monthStart + lunarDay - 1);
    }

    private static int[] jdToDate(int jd) {
        int a;
        int b;
        int c;
        if (jd > 2299160) {
            a = jd + 32044;
            b = (4 * a + 3) / 146097;
            c = a - (b * 146097) / 4;
        } else {
            b = 0;
            c = jd + 32082;
        }
        int d = (4 * c + 3) / 1461;
        int e = c - (1461 * d) / 4;
        int m = (5 * e + 2) / 153;
        int day = e - (153 * m + 2) / 5 + 1;
        int month = m + 3 - 12 * (m / 10);
        int year = b * 100 + d - 4800 + m / 10;
        return new int[]{day, month, year};
    }

    private static double newMoon(int k) {
        double t = k / 1236.85;
        double t2 = t * t;
        double t3 = t2 * t;
        double dr = PI / 180.0;

        double jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * t2 - 0.000000155 * t3;
        jd1 = jd1 + 0.00033 * Math.sin((166.56 + 132.87 * t - 0.009173 * t2) * dr);

        double m = 359.2242 + 29.10535608 * k - 0.0000333 * t2 - 0.00000347 * t3;
        double mpr = 306.0253 + 385.81691806 * k + 0.0107306 * t2 + 0.00001236 * t3;
        double f = 21.2964 + 390.67050646 * k - 0.0016528 * t2 - 0.00000239 * t3;

        double c1 = (0.1734 - 0.000393 * t) * Math.sin(m * dr) + 0.0021 * Math.sin(2 * dr * m);
        c1 = c1 - 0.4068 * Math.sin(mpr * dr) + 0.0161 * Math.sin(dr * 2 * mpr);
        c1 = c1 - 0.0004 * Math.sin(dr * 3 * mpr);
        c1 = c1 + 0.0104 * Math.sin(dr * 2 * f) - 0.0051 * Math.sin(dr * (m + mpr));
        c1 = c1 - 0.0074 * Math.sin(dr * (m - mpr)) + 0.0004 * Math.sin(dr * (2 * f + m));
        c1 = c1 - 0.0004 * Math.sin(dr * (2 * f - m)) - 0.0006 * Math.sin(dr * (2 * f + mpr));
        c1 = c1 + 0.0010 * Math.sin(dr * (2 * f - mpr)) + 0.0005 * Math.sin(dr * (2 * mpr + m));

        double deltaT;
        if (t < -11) {
            deltaT = 0.001 + 0.000839 * t + 0.0002261 * t2 - 0.00000845 * t3 - 0.000000081 * t * t3;
        } else {
            deltaT = -0.000278 + 0.000265 * t + 0.000262 * t2;
        }
        return jd1 + c1 - deltaT;
    }

    private static double sunLongitude(double jdn) {
        double t = (jdn - 2451545.0) / 36525.0;
        double t2 = t * t;
        double dr = PI / 180.0;

        double m = 357.5291 + 35999.0503 * t - 0.0001559 * t2 - 0.00000048 * t * t2;
        double l0 = 280.46645 + 36000.76983 * t + 0.0003032 * t2;
        double dl = (1.9146 - 0.004817 * t - 0.000014 * t2) * Math.sin(dr * m);
        dl = dl + (0.019993 - 0.000101 * t) * Math.sin(dr * 2 * m) + 0.00029 * Math.sin(dr * 3 * m);
        double l = (l0 + dl) * dr;
        l = l - PI * 2 * Math.floor(l / (PI * 2));
        return l;
    }

    private static int getSunLongitude(int dayNumber, double timeZone) {
        return (int) Math.floor(sunLongitude(dayNumber - 0.5 - timeZone / 24.0) / PI * 6);
    }

    private static int getNewMoonDay(int k, double timeZone) {
        return (int) Math.floor(newMoon(k) + 0.5 + timeZone / 24.0);
    }

    private static int getLunarMonth11(int year, double timeZone) {
        int off = jdFromDate(31, 12, year) - 2415021;
        int k = (int) Math.floor(off / SYNODIC_MONTH);
        int nm = getNewMoonDay(k, timeZone);
        if (getSunLongitude(nm, timeZone) >= 9) {
            nm = getNewMoonDay(k - 1, timeZone);
        }
        return nm;
    }

    private static int getLeapMonthOffset(int a11, double timeZone) {
        int k = (int) Math.floor((a11 - NEW_MOON_EPOCH) / SYNODIC_MONTH + 0.5);
        int last = 0;
        int i = 1;
        int arc = getSunLongitude(getNewMoonDay(k + i, timeZone), timeZone);
        do {
            last = arc;
            i++;
            arc = getSunLongitude(getNewMoonDay(k + i, timeZone), timeZone);
        } while (arc != last && i < 14);
        return i - 1;
    }
}
