package com.busanfit.diagnosis.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class OpeningCalendarTest {
    private static final LocalDate VISIT = LocalDate.of(2026, 12, 7);

    @ParameterizedTest
    @ValueSource(strings = {"12월 1일, 7일", "12월 1·7일", "12월 1일 및 7일", "12월 1일(화)~7일(월)",
            "12월 1일과 12월 7일", "1일, 12월 7일"})
    void unresolvedDateListsAndRangesDoNotExcludeEitherVisit(String dates) {
        var scope = OpeningCalendar.from(dates + " 특별 개방 10:00~16:00");
        assertThat(scope.includes(VISIT.withDayOfMonth(1))).isTrue();
        assertThat(scope.includes(VISIT)).isTrue();
    }

    @Test
    void unsupportedWeekdayListsAndExclusionsNeverRuleOutAnyDay() {
        for (String weekday : "월화수목금토일".split("")) {
            for (String expression : new String[]{"월 및 " + weekday + "요일", weekday + "요일 제외 매일",
                    weekday + "요일 외에도", "날씨에 따라 " + weekday + "요일"}) {
                var scope = OpeningCalendar.from(expression + " 특별 개방");
                for (int offset = 0; offset < 7; offset++) {
                    assertThat(scope.includes(VISIT.plusDays(offset))).as(expression).isTrue();
                }
            }
        }
    }

    @Test
    void simpleWeekdayAndWrappingRangeRetainTheirExactScope() {
        var single = OpeningCalendar.from("매주 수요일 특별 개방");
        var range = OpeningCalendar.from("토~월요일 09:00~17:00");
        for (int offset = 0; offset < 7; offset++) {
            assertThat(single.includes(VISIT.plusDays(offset))).isEqualTo(offset == 2);
            assertThat(range.includes(VISIT.plusDays(offset))).isEqualTo(offset == 0 || offset >= 5);
        }
    }

    @Test
    void aSingleExplicitDateStillExcludesOtherMondays() {
        var scope = OpeningCalendar.from("2026년 12월 14일(월) 특별 개방 10:00~16:00");
        assertThat(scope.includes(VISIT)).isFalse();
        assertThat(scope.includes(VISIT.plusWeeks(1))).isTrue();
        assertThat(scope.includes(VISIT.plusWeeks(1).plusYears(1))).isFalse();
    }
}
