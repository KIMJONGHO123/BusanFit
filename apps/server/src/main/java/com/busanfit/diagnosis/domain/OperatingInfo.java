package com.busanfit.diagnosis.domain;

import java.time.Instant;
import java.util.List;

public record OperatingInfo(Instant assessedAt, List<Observation> observations) {
    public enum Condition { CLOSED_DAY, HOURS, OTHER_LIMIT }
    public record Observation(Condition condition, String text, String source, Instant checkedAt,
                              OpeningCalendar openingCalendar) {
        public Observation(Condition condition, String text, String source, Instant checkedAt) {
            this(condition, text, source, checkedAt, null);
        }
    }

    public OperatingInfo {
        observations = List.copyOf(observations);
    }

    public static OperatingInfo missing() {
        return new OperatingInfo(null, List.of());
    }
}
