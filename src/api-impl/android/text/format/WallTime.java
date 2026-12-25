/* SPDX-License-Identifier: MIT */
package android.text.format;

import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 * What {@link Time} asks of libcore's ZoneInfo.WallTime, on java.util's zones. No tzdata ships with
 * our libcore: ZoneInfo crashes without it, java.util answers GMT for the names it can't find.
 */
final class WallTime {
	private static final long DAY = 24 * 60 * 60 * 1000L;

	private int year, month, monthDay, hour, minute, second, weekDay, yearDay, gmtOffset;
	private int isDst; // -1: unknown

	/** Takes over the fields of the time, in seconds since the epoch. */
	void localtime(int seconds, TimeZone zone) {
		Calendar calendar = new GregorianCalendar(zone);
		calendar.setTimeInMillis(seconds * 1000L);
		year = calendar.get(Calendar.YEAR);
		month = calendar.get(Calendar.MONTH);
		monthDay = calendar.get(Calendar.DAY_OF_MONTH);
		hour = calendar.get(Calendar.HOUR_OF_DAY);
		minute = calendar.get(Calendar.MINUTE);
		second = calendar.get(Calendar.SECOND);
		weekDay = calendar.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY;
		yearDay = calendar.get(Calendar.DAY_OF_YEAR) - 1;
		gmtOffset = (calendar.get(Calendar.ZONE_OFFSET) + calendar.get(Calendar.DST_OFFSET)) / 1000;
		isDst = calendar.get(Calendar.DST_OFFSET) != 0 ? 1 : 0;
	}

	/**
	 * The time of year to second in seconds since the epoch, which also normalizes the fields. -1, and
	 * unchanged fields, for a time that the zone skips or that isn't in 32 bits.
	 */
	int mktime(TimeZone zone) {
		Calendar calendar = new GregorianCalendar(TimeZone.getTimeZone("GMT"));
		calendar.clear();
		calendar.set(year, month, monthDay, hour, minute, second);
		Long millis = toInstant(calendar.getTimeInMillis(), zone);
		if (millis == null || millis / 1000 != (int)(millis / 1000)) {
			return -1;
		}
		int seconds = (int)(millis / 1000);
		localtime(seconds, zone);
		return seconds;
	}

	private Long toInstant(long wall, TimeZone zone) {
		// Around a change of the offset one of the two holds, both where the clock repeats an hour.
		for (int offset : new int[] {zone.getOffset(wall - DAY), zone.getOffset(wall + DAY)}) {
			long instant = wall - offset;
			if (zone.getOffset(instant) == offset && (isDst < 0 || isDst == dstAt(instant, zone))) {
				return instant;
			}
		}
		if (isDst < 0 || (isDst > 0 && zone.getDSTSavings() == 0)) {
			return null;
		}
		return wall - zone.getRawOffset() - (isDst > 0 ? zone.getDSTSavings() : 0);
	}

	private static int dstAt(long instant, TimeZone zone) {
		return zone.inDaylightTime(new Date(instant)) ? 1 : 0;
	}

	int getYear() {
		return year;
	}

	void setYear(int year) {
		this.year = year;
	}

	int getMonth() {
		return month;
	}

	void setMonth(int month) {
		this.month = month;
	}

	int getMonthDay() {
		return monthDay;
	}

	void setMonthDay(int monthDay) {
		this.monthDay = monthDay;
	}

	int getHour() {
		return hour;
	}

	void setHour(int hour) {
		this.hour = hour;
	}

	int getMinute() {
		return minute;
	}

	void setMinute(int minute) {
		this.minute = minute;
	}

	int getSecond() {
		return second;
	}

	void setSecond(int second) {
		this.second = second;
	}

	/** 0 for Sunday. */
	int getWeekDay() {
		return weekDay;
	}

	void setWeekDay(int weekDay) {
		this.weekDay = weekDay;
	}

	/** 0 for the first of January. */
	int getYearDay() {
		return yearDay;
	}

	void setYearDay(int yearDay) {
		this.yearDay = yearDay;
	}

	/** Seconds east of GMT. */
	int getGmtOffset() {
		return gmtOffset;
	}

	void setGmtOffset(int gmtOffset) {
		this.gmtOffset = gmtOffset;
	}

	int getIsDst() {
		return isDst;
	}

	void setIsDst(int isDst) {
		this.isDst = isDst;
	}
}
