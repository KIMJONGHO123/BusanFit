package com.busanfit.diagnosis.domain;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.regex.Pattern;

/** Calendar scope of a possible opening. It is never evidence that a visit is safe. */
public record OpeningCalendar(MonthDay date, Integer year, int weekdays) {
    private static final int EVERY_DAY = 127;
    private static final OpeningCalendar UNSPECIFIED = new OpeningCalendar(null, null, EVERY_DAY);
    private static final String DAYS = "월화수목금토일";
    private static final String DATE = "(?<![\\d:])(?:(?<year>\\d{4})\\s*(?:년|[./-])\\s*)?"
            + "(?<month>\\d{1,2})\\s*(?:월|[./-])\\s*(?<day>\\d{1,2})(?:\\s*일)?(?![\\d:])"
            + "(?:\\s*\\([월화수목금토일](?:요일)?\\))?";
    private static final String WEEK = "(?:매주\\s*)?(?:(?<start>[월화수목금토일])(?:요일)?\\s*[~～–-]\\s*"
            + "(?<end>[월화수목금토일])요일|(?<single>[월화수목금토일])요일)";
    private static final Pattern CALENDAR = Pattern.compile(DATE + "|" + WEEK);
    private static final String CLOCK = "\\d{1,2}:\\d{2}";
    private static final Pattern NOTICE_TOKEN = Pattern.compile(
            CLOCK + "(?:\\s*[~～–-]\\s*" + CLOCK + ")?|추가|안내|개방|개관|개장|관람|운영|영업|시간|"
            + "변경|정상|특별|임시|대체|연장|단축|휴[관무]\\s*예외|[\\s:：·,.]");

    public static OpeningCalendar from(String clause) {
        var calendar = CALENDAR.matcher(clause);
        // A recognized fragment never suffices: every calendar form shares this whole-clause check.
        if (!calendar.find() || !onlyNoticeTokens(clause.substring(0, calendar.start()))
                || !onlyNoticeTokens(clause.substring(calendar.end()))) {
            return UNSPECIFIED;
        }
        if (calendar.group("month") != null) {
            String year = calendar.group("year");
            int month = Integer.parseInt(calendar.group("month"));
            int day = Integer.parseInt(calendar.group("day"));
            try {
                return new OpeningCalendar(MonthDay.of(month, day), year == null ? null : Integer.valueOf(year), EVERY_DAY);
            } catch (DateTimeException ignored) {
                return UNSPECIFIED;
            }
        }
        String single = calendar.group("single");
        int start = DAYS.indexOf(single == null ? calendar.group("start") : single);
        int end = single == null ? DAYS.indexOf(calendar.group("end")) : start;
        int mask = 0;
        for (int i = 0; i <= Math.floorMod(end - start, 7); i++) {
            mask |= 1 << ((start + i) % 7);
        }
        return new OpeningCalendar(null, null, mask);
    }

    private static boolean onlyNoticeTokens(String fragment) {
        return NOTICE_TOKEN.matcher(fragment).replaceAll("").isEmpty();
    }

    public boolean includes(LocalDate day) {
        return (date == null || date.equals(MonthDay.from(day))) && (year == null || year == day.getYear())
                && (weekdays & (1 << (day.getDayOfWeek().getValue() - 1))) != 0;
    }
}
