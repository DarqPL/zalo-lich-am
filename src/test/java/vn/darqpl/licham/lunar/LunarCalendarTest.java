package vn.darqpl.licham.lunar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class LunarCalendarTest {

    static Stream<Arguments> tetDates() {
        return Stream.of(
                Arguments.of(2020, 1, 25),
                Arguments.of(2021, 2, 12),
                Arguments.of(2022, 2, 1),
                Arguments.of(2023, 1, 22),
                Arguments.of(2024, 2, 10),
                Arguments.of(2025, 1, 29),
                Arguments.of(2026, 2, 17),
                Arguments.of(2027, 2, 6),
                Arguments.of(2028, 1, 26),
                Arguments.of(2029, 2, 13),
                Arguments.of(2030, 2, 2)
        );
    }

    @ParameterizedTest(name = "Tet {0}: {1}/{2}")
    @MethodSource("tetDates")
    void tetDatesMatchTheVietnameseCalendar(int lunarYear, int month, int day) {
        LunarDate lunar = LunarCalendar.solarToLunar(day, month, lunarYear);
        assertThat(lunar).isEqualTo(new LunarDate(1, 1, lunarYear, false));
        assertThat(LunarCalendar.lunarToSolar(1, 1, lunarYear, false)).isEqualTo(LocalDate.of(lunarYear, month, day));
    }

    @Test
    void convertsHistoricDate() {
        // 2 September 1945 was 26/7 Ất Dậu in the Vietnamese lunar calendar.
        LunarDate lunar = LunarCalendar.solarToLunar(2, 9, 1945);
        assertThat(lunar).isEqualTo(new LunarDate(26, 7, 1945, false));
        assertThat(LunarCalendar.lunarToSolar(26, 7, 1945, false)).isEqualTo(LocalDate.of(1945, 9, 2));
    }

    @Test
    void roundTripsEveryDayBetween2000And2035() {
        LocalDate date = LocalDate.of(2000, 1, 1);
        LocalDate end = LocalDate.of(2035, 12, 31);
        while (!date.isAfter(end)) {
            LunarDate lunar = LunarCalendar.solarToLunar(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
            assertThat(lunar.day()).isBetween(1, 30);
            assertThat(lunar.month()).isBetween(1, 12);
            LocalDate back = LunarCalendar.lunarToSolar(lunar.day(), lunar.month(), lunar.year(), lunar.leap());
            assertThat(back).as("round trip for %s (lunar %s)", date, lunar).isEqualTo(date);
            date = date.plusDays(1);
        }
    }

    @ParameterizedTest
    @CsvSource({"2023, 2", "2025, 6", "2028, 5"})
    void detectsLeapMonths(int year, int expectedMonth) {
        Set<Integer> leapMonths = new HashSet<>();
        LocalDate date = LocalDate.of(year, 1, 1);
        while (date.getYear() == year) {
            LunarDate lunar = LunarCalendar.solarToLunar(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
            if (lunar.leap()) {
                leapMonths.add(lunar.month());
            }
            date = date.plusDays(1);
        }
        assertThat(leapMonths).containsExactly(expectedMonth);
    }

    @Test
    void convertsDatesInsideALeapMonth() {
        LocalDate date = LocalDate.of(2025, 1, 1);
        while (date.getYear() == 2025) {
            LunarDate lunar = LunarCalendar.solarToLunar(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
            if (lunar.leap() && lunar.day() == 1) {
                assertThat(LunarCalendar.lunarToSolar(1, lunar.month(), lunar.year(), true)).isEqualTo(date);
                LocalDate regular = LunarCalendar.lunarToSolar(1, lunar.month(), lunar.year(), false);
                assertThat(regular).isNotNull().isBefore(date);
                return;
            }
            date = date.plusDays(1);
        }
        throw new AssertionError("Expected a leap month in 2025");
    }

    @Test
    void rejectsDay30InAShortMonthAndFallsBackToDay29ForOccurrences() {
        // Lunar month 2 of 2026 only has 29 days.
        assertThat(LunarCalendar.lunarToSolar(30, 2, 2026, false)).isNull();
        LocalDate day29 = LunarCalendar.lunarToSolar(29, 2, 2026, false);
        assertThat(day29).isNotNull();

        LocalDate next = LunarCalendar.nextOccurrence(30, 2, LocalDate.of(2026, 1, 1));
        assertThat(next).isEqualTo(day29);
        assertThat(LunarCalendar.solarToLunar(next.getDayOfMonth(), next.getMonthValue(), next.getYear()))
                .isEqualTo(new LunarDate(29, 2, 2026, false));
    }

    @Test
    void rejectsNonExistentLeapMonth() {
        // 2026 has no leap month at all.
        assertThat(LunarCalendar.lunarToSolar(15, 6, 2026, true)).isNull();
    }

    @Test
    void nextOccurrenceIsInclusiveOfTodayAndRollsToNextYear() {
        LocalDate today = LocalDate.of(2026, 12, 31);
        // 31/12/2026 is lunar 23/11/2026.
        assertThat(LunarCalendar.nextOccurrence(23, 11, today)).isEqualTo(today);
        // The following 23/11 falls in lunar year 2027 (20/12/2027).
        assertThat(LunarCalendar.nextOccurrence(23, 11, LocalDate.of(2027, 1, 1))).isEqualTo(LocalDate.of(2027, 12, 20));
        // Lunar 15/8/2027 falls on 15/09/2027.
        assertThat(LunarCalendar.nextOccurrence(15, 8, today)).isEqualTo(LocalDate.of(2027, 9, 15));
    }

    @Test
    void nextTetCountsDownFromToday() {
        LunarCalendar.Tet tet = LunarCalendar.nextTet(LocalDate.of(2026, 12, 31));
        assertThat(tet.date()).isEqualTo(LocalDate.of(2027, 2, 6));
        assertThat(tet.lunarYear()).isEqualTo(2027);
        assertThat(tet.daysLeft()).isEqualTo(37);

        LunarCalendar.Tet onTet = LunarCalendar.nextTet(LocalDate.of(2027, 2, 6));
        assertThat(onTet.date()).isEqualTo(LocalDate.of(2027, 2, 6));
        assertThat(onTet.daysLeft()).isZero();

        LunarCalendar.Tet next = LunarCalendar.nextTet(LocalDate.of(2027, 2, 7));
        assertThat(next.date()).isEqualTo(LocalDate.of(2028, 1, 26));
        assertThat(next.lunarYear()).isEqualTo(2028);
    }

    @Test
    void rejectsInvalidLunarInputForOccurrences() {
        assertThatThrownBy(() -> LunarCalendar.nextOccurrence(31, 1, LocalDate.of(2026, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LunarCalendar.nextOccurrence(15, 13, LocalDate.of(2026, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
