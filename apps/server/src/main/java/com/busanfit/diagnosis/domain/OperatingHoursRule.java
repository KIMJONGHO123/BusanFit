package com.busanfit.diagnosis.domain;

import com.busanfit.diagnosis.domain.OperatingInfo.Condition;
import com.busanfit.diagnosis.domain.OperatingInfo.Observation;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class OperatingHoursRule extends CoreRules.Base {
    private static final Pattern CLOSED = Pattern.compile("(?:매주\\s*)?([월화수목금토일])요일(?:\\s*(?:휴무|휴관))?");
    private static final Pattern HOURS = Pattern.compile(
            "(?:매일\\s*)?([01]?\\d|2[0-3]):([0-5]\\d)\\s*~\\s*([01]?\\d|2[0-4]):([0-5]\\d)");
    private static final Duration MAX_AGE = Duration.ofDays(30);

    OperatingHoursRule() {
        super("OPERATING_HOURS", RuleResult.Importance.IMPORTANT);
    }

    @Override
    public List<RuleResult.Target> targets(DiagnosisContext context) {
        return stopTargets(context);
    }

    @Override
    public List<RuleResult> evaluate(DiagnosisContext context, DiagnosisSchedule schedule, RuleResult.Target target) {
        var info = context.stops().get(target.stopIndex()).operatingInfo();
        if (info.observations().isEmpty()) {
            return List.of(unavailable(target, "방문 장소와 일치하는 수집 운영정보를 확인하지 못했습니다."));
        }
        var timing = schedule.stops().get(target.stopIndex());
        var results = new ArrayList<RuleResult>();
        for (var condition : Condition.values()) {
            var observations = observationsFor(condition, info, context.start().toLocalDate(), timing);
            if (condition != Condition.OTHER_LIMIT || !observations.isEmpty()) {
                var finding = check(target, context.start().toLocalDate(), timing, info, condition, observations);
                results.add(new RuleResult(id(), scope(), importance(), target, finding.evaluationStatus(),
                        finding.outcome(), condition.name(), finding.reason(), finding.adjustment()));
            }
        }
        return results;
    }

    private RuleResult check(RuleResult.Target target, LocalDate travelDay, DiagnosisSchedule.StopTiming timing,
                             OperatingInfo info, Condition condition, List<Observation> observations) {
        String label = switch (condition) {
            case CLOSED_DAY -> "휴무일";
            case HOURS -> "운영시간";
            case OTHER_LIMIT -> "추가 운영조건";
        };
        if (observations.isEmpty()) {
            return unavailable(target, label + " 자료가 없습니다.");
        }
        String evidence = observations.stream().map(o -> o.source() + " " + o.text() + " ("
                + (o.checkedAt() == null ? "확인시각 미상" : o.checkedAt()) + ")").collect(Collectors.joining(" / "));
        String prefix = label + " · " + evidence + " · ";
        var policies = new LinkedHashSet<Window>();
        for (var observation : observations) {
            var at = observation.checkedAt();
            if (at == null || info.assessedAt() == null || at.isAfter(info.assessedAt())
                    || at.isBefore(info.assessedAt().minus(MAX_AGE))) {
                return unavailable(target, prefix + "진단 시점 기준 30일 이내의 근거를 확인하지 못했습니다.");
            }
            // An opening on specific days can qualify a regular closure. It cannot establish a general day policy.
            if (condition == Condition.CLOSED_DAY && observation.openingCalendar() != null) {
                continue;
            }
            var policy = parse(condition, observation.text());
            if (policy == null) {
                return unavailable(target, prefix + "적용 범위·예외를 확정할 수 없는 표현입니다.");
            }
            policies.add(policy);
        }
        if (condition == Condition.CLOSED_DAY && observations.stream().anyMatch(o -> o.openingCalendar() != null)
                && policies.stream().noneMatch(policy -> policy.weekday() == 0)) {
            return unavailable(target, prefix + "날짜별 개방 안내가 있어 해당 방문일의 휴무 여부를 확정할 수 없습니다.");
        }
        if (policies.size() != 1) {
            return unavailable(target, prefix + "출처별 운영조건이 다릅니다.");
        }
        Window policy = policies.iterator().next();
        if (condition == Condition.CLOSED_DAY) {
            LocalDate first = timing.stayStart() == null ? travelDay : timing.stayStart().toLocalDate();
            LocalDate last = timing.departure() == null ? first : timing.departure().minusNanos(1).toLocalDate();
            int daysToClosed = Math.floorMod(policy.weekday() - first.getDayOfWeek().getValue(), 7);
            boolean closed = policy.weekday() > 0 && !first.plusDays(daysToClosed).isAfter(last);
            return result(target, closed, prefix + (closed ? "방문일이 휴무일입니다." : "방문일이 지정 휴무일에 해당하지 않습니다."),
                    "휴무일을 피해 방문 날짜를 변경해 주세요.");
        }
        if (timing.stayStart() == null || timing.departure() == null) {
            return unavailable(target, prefix + "예정 방문 구간을 계산할 수 없습니다.");
        }
        OffsetDateTime midnight = timing.stayStart().toLocalDate().atStartOfDay().atOffset(timing.stayStart().getOffset());
        boolean outside = !(policy.open() == 0 && policy.close() == 1440)
                && (timing.stayStart().isBefore(midnight.plusMinutes(policy.open()))
                || timing.departure().isAfter(midnight.plusMinutes(policy.close())));
        return result(target, outside, prefix + (outside ? "방문 구간이 운영시간을 벗어납니다." : "방문 구간이 운영시간 안에 있습니다."),
                "입장부터 퇴장까지 운영시간 안에 들도록 방문시간이나 체류시간을 조정해 주세요.");
    }

    private RuleResult result(RuleResult.Target target, boolean violated, String reason, String adjustment) {
        return new RuleResult(id(), scope(), importance(), target, RuleResult.EvaluationStatus.EVALUATED,
                violated ? RuleResult.Outcome.ADJUSTMENT_REQUIRED : RuleResult.Outcome.PASS, id(), reason,
                violated ? adjustment : null);
    }

    private record Window(int weekday, int open, int close) { }

    static List<Observation> observationsFor(Condition condition, OperatingInfo info, LocalDate travelDay,
                                             DiagnosisSchedule.StopTiming timing) {
        var fields = info.observations().stream().filter(o -> o.condition() == condition).toList();
        if (fields.stream().noneMatch(o -> o.openingCalendar() != null)) {
            return fields;
        }
        LocalDate first = timing.stayStart() == null ? travelDay : timing.stayStart().toLocalDate();
        LocalDate last = timing.departure() == null ? first : timing.departure().minusNanos(1).toLocalDate();
        var regular = fields.stream().filter(o -> o.openingCalendar() == null).toList();
        for (var observation : regular) {
            var match = CLOSED.matcher(observation.text());
            if (!match.matches()) {
                continue;
            }
            int weekday = "월화수목금토일".indexOf(match.group(1)) + 1;
            LocalDate firstClosure = first.plusDays(Math.floorMod(weekday - first.getDayOfWeek().getValue(), 7));
            if (firstClosure.isAfter(last)) {
                return regular;
            }
            var exceptions = fields.stream().filter(o -> o.openingCalendar() != null).toList();
            // One confirmed closure anywhere in the visit suffices. Bound work even for malformed long stays.
            for (int i = 0; i <= exceptions.size(); i++) {
                LocalDate day = firstClosure.plusWeeks(i);
                if (day.isAfter(last)) {
                    break;
                }
                if (exceptions.stream().noneMatch(o -> o.openingCalendar().includes(day))) {
                    return regular;
                }
            }
            return fields.stream().filter(o -> o.openingCalendar() == null || o.openingCalendar().includes(firstClosure)).toList();
        }
        return fields;
    }

    private Window parse(Condition condition, String text) {
        if (condition == Condition.CLOSED_DAY) {
            if ("연중무휴".equals(text)) {
                return new Window(0, 0, 0);
            }
            var match = CLOSED.matcher(text);
            return match.matches() ? new Window("월화수목금토일".indexOf(match.group(1)) + 1, 0, 0) : null;
        }
        if (condition != Condition.HOURS) {
            return null;
        }
        if (List.of("상시 개방", "24시간 개방", "24시간").contains(text)) {
            return new Window(0, 0, 1440);
        }
        var match = HOURS.matcher(text);
        if (!match.matches()) {
            return null;
        }
        int open = Integer.parseInt(match.group(1)) * 60 + Integer.parseInt(match.group(2));
        int close = Integer.parseInt(match.group(3)) * 60 + Integer.parseInt(match.group(4));
        return close > open && close <= 1440 ? new Window(0, open, close) : null;
    }
}
