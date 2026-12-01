package com.busanfit.diagnosis.domain;

import static com.busanfit.diagnosis.domain.OperatingInfo.Condition.CLOSED_DAY;
import static com.busanfit.diagnosis.domain.OperatingInfo.Condition.HOURS;
import static com.busanfit.diagnosis.domain.RuleResult.Outcome.ADJUSTMENT_REQUIRED;
import static com.busanfit.diagnosis.domain.RuleResult.Outcome.PASS;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class OperatingHoursRuleTest {
    private static final Instant NOW = DiagnosisFixtures.CLOCK.instant();

    private OperatingInfo.Observation observation(OperatingInfo.Condition condition, String text) {
        return new OperatingInfo.Observation(condition, text, "자료 A", NOW);
    }

    private DiagnosisResult evaluate(long stay, Long route, OperatingInfo.Observation... fields) {
        var original = DiagnosisFixtures.context(36000, new long[]{stay}, new Long[]{route}, new String[]{"26"});
        var stop = original.stops().getFirst();
        var enriched = new DiagnosisContext.Stop(stop.placeId(), null, stay, 0, stop.place(),
                stop.recommendedTotalStaySeconds(), new OperatingInfo(NOW, List.of(fields)));
        return DiagnosisFixtures.engine().diagnose(new DiagnosisContext(original.start(), original.end(),
                original.departure(), List.of(enriched), original.segments()));
    }

    private List<RuleResult> operating(DiagnosisResult result) {
        return result.ruleResults().stream().filter(r -> r.ruleId().equals("OPERATING_HOURS")).toList();
    }

    @Test
    void confirmedMondayClosureSurvivesUnknownRouteAndAmbiguousAdmissionTime() {
        var result = evaluate(100, null, observation(CLOSED_DAY, "매주 월요일"), observation(HOURS, "입장 마감 별도"));
        assertThat(result.decision()).isEqualTo(DiagnosisDecision.ADJUSTMENT_REQUIRED);
        assertThat(result.verificationStatus()).isEqualTo(VerificationStatus.PARTIAL);
        assertThat(operating(result)).extracting(RuleResult::outcome).containsExactly(ADJUSTMENT_REQUIRED, null);
    }

    @Test
    void exactOpeningAndClosingPassButOneSecondBeyondClosingFails() {
        var day = observation(CLOSED_DAY, "연중무휴");
        var hours = observation(HOURS, "매일 09:00~18:00");
        assertThat(operating(evaluate(32400, 0L, day, hours))).extracting(RuleResult::outcome)
                .containsExactly(PASS, PASS);
        assertThat(operating(evaluate(32401, 0L, day, hours))).extracting(RuleResult::outcome)
                .containsExactly(PASS, ADJUSTMENT_REQUIRED);
        assertThat(operating(evaluate(300, 0L, day, observation(HOURS, "09:01~18:00"))))
                .extracting(RuleResult::outcome).containsExactly(PASS, ADJUSTMENT_REQUIRED);
    }

    @Test
    void conflictingSchedulesUnsupportedExceptionsAndExtraLimitsStayVisible() {
        var result = evaluate(300, 0L, observation(CLOSED_DAY, "매주 월요일 (공휴일 제외)"),
                observation(HOURS, "09:00~18:00"), new OperatingInfo.Observation(HOURS, "09:00~17:00", "자료 B", NOW),
                observation(OperatingInfo.Condition.OTHER_LIMIT, "휴게시간 12:00~13:00"));
        assertThat(operating(result)).hasSize(3).allMatch(r -> r.outcome() == null);
        assertThat(operating(result).get(1).reason()).contains("자료 A", "자료 B", "출처별");
    }

    @Test
    void cutoffUsesElapsedTimeAndRejectsMissingAndFutureObservations() {
        var cutoff = NOW.minus(Duration.ofDays(30));
        var valid = new OperatingInfo.Observation(CLOSED_DAY, "매주 월요일", "자료", cutoff);
        assertThat(operating(evaluate(300, 0L, valid)).getFirst().outcome()).isEqualTo(ADJUSTMENT_REQUIRED);
        for (var rejected : new Instant[]{cutoff.minusNanos(1), null, NOW.plusSeconds(1)}) {
            assertThat(operating(evaluate(300, 0L, new OperatingInfo.Observation(CLOSED_DAY, "매주 월요일",
                    "자료", rejected))).getFirst().outcome()).isNull();
        }
    }

    @Test
    void missingIntervalOrUnknownArrivalCannotPassHours() {
        assertThat(operating(evaluate(300, null, observation(HOURS, "상시 개방")))).allMatch(r -> r.outcome() == null);
        assertThat(operating(evaluate(300, 0L, observation(HOURS, "매일")))).allMatch(r -> r.outcome() == null);
    }
}
