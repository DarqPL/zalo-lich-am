package vn.darqpl.licham.lunar;

/**
 * A date in the Vietnamese lunar calendar (UTC+7).
 *
 * @param leap whether this date falls in a leap month (thang nhuan)
 */
public record LunarDate(int day, int month, int year, boolean leap) {
}
