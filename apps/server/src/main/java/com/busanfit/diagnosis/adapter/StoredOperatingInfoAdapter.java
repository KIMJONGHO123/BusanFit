package com.busanfit.diagnosis.adapter;

import com.busanfit.diagnosis.application.port.OperatingInfoPort;
import com.busanfit.diagnosis.domain.DiagnosisContext.Place;
import com.busanfit.diagnosis.domain.OpeningCalendar;
import com.busanfit.diagnosis.domain.OperatingInfo;
import com.busanfit.diagnosis.domain.OperatingInfo.Condition;
import com.busanfit.diagnosis.domain.OperatingInfo.Observation;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class StoredOperatingInfoAdapter implements OperatingInfoPort {
    private static final Pattern DAY_NOTE = Pattern.compile(
            "휴[무관장원업]|운영\\s*요일|개방일|운영일|(?:정상|특별|임시|대체)\\s*(?:개방|개관|개장|운영|영업)");
    private static final Pattern CALENDAR = Pattern.compile(
            "\\d{1,2}\\s*월\\s*\\d{1,2}\\s*일|\\d{1,2}[./-]\\d{1,2}(?!\\d)|[월화수목금토일]요일|휴일|주말|평일");
    private static final Pattern CLOSURE_NOTICE = Pattern.compile("휴[무관장원업](?!\\s*예외)");
    private static final Pattern SPECIAL_OPENING = Pattern.compile("(?:정상|특별|임시|대체)\\s*(?:개방|개관|개장|운영|영업)");
    private static final Pattern OPENING_STATEMENT = Pattern.compile(
            "(?:휴일|요일|주말|평일|\\d일)(?:에는|에도|은|에)?\\s*(?:개방|개관|개장|운영|영업)"
            + "|[0-9]{1,2}:[0-9]{2}\\s*(?:까지\\s*)?(?:개방|개관|개장|운영|영업)");
    private static final Pattern FEE = Pattern.compile("요금|가격|입장료|이용료|관람료|할인|[0-9]\\s*원");
    private static final Pattern HOURS_NOTE = Pattern.compile(
            "(?:운영|개방|개관|이용|관람|영업)\\s*시간|(?:단축|연장|야간)\\s*(?:개방|개관|운영|영업)");
    private static final Pattern ACCESS_NOTE = Pattern.compile("입장.{0,8}(마감|시간)|휴게\\s*시간|휴식\\s*시간|브레이크");
    private static final Pattern CLOCK_TIME = Pattern.compile("[0-9]{1,2}:[0-9]{2}");
    private static final Pattern SCHEDULE_TIME = Pattern.compile(
            "(?:" + CALENDAR.pattern() + ")\\s*(?:\\([월화수목금토일](?:요일)?\\))?\\s*[:：]?\\s*(?:오전|오후)?\\s*"
                    + "(?:\\d{1,2}:\\d{2}|\\d{1,2}시)");
    private static final String BOOKING = "예약\\s*(?:오픈|접수|시작)";
    private static final String BOOKING_SLOT = "(?:[월화수목금토일]요일|\\d{1,2}월\\s*\\d{1,2}일)(?:에)?\\s*"
            + "(?:오전|오후)?\\s*(?:\\d{1,2}(?::\\d{2}|시)(?:\\s*\\d{1,2}분)?\\s*)?(?:부터\\s*)?";
    private static final Pattern BOOKING_TIME = Pattern.compile(
            BOOKING_SLOT + BOOKING + "|" + BOOKING + "\\s*[:：]?\\s*(?:매주\\s*)?" + BOOKING_SLOT);
    private static final Pattern GUIDE_TITLE = Pattern.compile("(?:한국어|외국어)?\\s*안내\\s*서비스|(?:숲|문화관광)\\s*해설(?:\\s*서비스)?");
    // Match a named optional activity followed only by its timetable. Mixed prose retains review coverage.
    private static final Pattern GUIDE_TIMETABLE = Pattern.compile(
            "\\s*\\[?\\s*(?:숲\\s*해설|문화관광\\s*해설|가이드\\s*투어)\\s*\\]?\\s*"
            + "(?:운영기간|운영시간|해설시간|시간|매주|매일|평일|주말|[월화수목금토일]요일|"
            + "[0-9월일시분\\s:/~.,()\\-])+");
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public StoredOperatingInfoAdapter(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public OperatingInfo find(String placeId, Place place, Instant assessedAt) {
        try {
            return jdbc.query("""
                    SELECT t.details,t.field_status,b.details,b.field_status FROM tourapi_place t
                    LEFT JOIN place_link l ON t.content_id=l.content_id AND l.status='CONNECTED'
                        AND t.region_code='26' AND t.latitude=? AND t.longitude=?
                    LEFT JOIN busan_attraction b ON b.uc_seq=l.uc_seq AND b.region_code='26'
                    WHERE t.content_id=? AND t.name=? AND t.address=? AND t.address<>'' AND t.region_code=?
                    """, rows -> {
                if (!rows.next()) {
                    return OperatingInfo.missing();
                }
                var observations = new ArrayList<Observation>();
                readSource(observations, "한국관광공사", rows.getString(1), rows.getString(2), false);
                if (rows.getString(3) != null) {
                    readSource(observations, "부산광역시", rows.getString(3), rows.getString(4), true);
                }
                return new OperatingInfo(assessedAt, observations);
            }, place.coordinate().latitude(), place.coordinate().longitude(), placeId.substring("tourapi-".length()),
                    place.name(), place.address(), place.region().value());
        } catch (DataAccessException | tools.jackson.core.JacksonException ex) {
            return OperatingInfo.missing();
        }
    }

    private void readSource(List<Observation> into, String source, String details, String states, boolean local) {
        var values = mapper.readTree(details);
        var metadata = mapper.readTree(states);
        add(into, source, values, metadata, "closedDays", Condition.CLOSED_DAY);
        add(into, source, values, metadata, "hoursText", Condition.HOURS);
        String periodKey = local ? "usageDays" : "seasonText";
        String period = values.path(periodKey).asText("");
        if (!period.isBlank()) {
            addNote(into, source, metadata.path(periodKey), local ? "운영일" : "이용 시기", period, true);
        }
        // A source can place a holiday opening exception in the hours field, or revised hours in the day field.
        String hours = values.path("hoursText").asText("");
        for (String clause : venueClauses(hours)) {
            if (!CLOSURE_NOTICE.matcher(clause).find() && datedOpening(clause, true)) {
                addDatedOpening(into, source, metadata.path("hoursText"), clause);
            } else if (DAY_NOTE.matcher(clause).find()) {
                into.add(observation(source, metadata.path("hoursText"), "운영시간 안내 · " + clause, Condition.CLOSED_DAY));
            }
        }
        String days = values.path("closedDays").asText("");
        if (HOURS_NOTE.matcher(days).find() || CLOCK_TIME.matcher(days).find()) {
            into.add(observation(source, metadata.path("closedDays"), "휴무일 안내 · " + days, Condition.HOURS));
        }
        if (!local) {
            for (var item : values.path("additionalInformation")) {
                addNote(into, source, metadata.path("additionalInformation"), item.path("name").asText(""),
                        item.path("text").asText(""), false);
            }
        }
    }

    private void addNote(List<Observation> into, String source, JsonNode field, String title, String body,
                         boolean operatingPeriod) {
        if (body.isBlank()) {
            return;
        }
        if (GUIDE_TITLE.matcher(title.strip()).matches()) {
            String timetable = body.strip().replaceAll("(?i)<br\\s*/?>", "\n");
            if (GUIDE_TIMETABLE.matcher(timetable).matches()) {
                return;
            }
            // A general venue notice may follow a service schedule in the same item.
            String[] clauses = timetable.split("(?:\\.\\s+|;\\s*|\\R)", 2);
            if (clauses.length == 2 && GUIDE_TIMETABLE.matcher(clauses[0]).matches()) {
                body = clauses[1];
            }
        }
        for (String clause : venueClauses(body)) {
            if (!clause.isBlank()) {
                classifyNote(into, source, field, (title + " " + clause).strip(), operatingPeriod);
            }
        }
    }

    private String[] venueClauses(String text) {
        return BOOKING_TIME.matcher(text).replaceAll("").split("※|;|\\.\\s+|\\R|(?i:<br\\s*/?>)");
    }

    private void classifyNote(List<Observation> into, String source, JsonNode field, String note,
                              boolean operatingPeriod) {
        boolean days = DAY_NOTE.matcher(note).find();
        boolean hours = HOURS_NOTE.matcher(note).find();
        boolean access = ACCESS_NOTE.matcher(note).find();
        boolean fee = FEE.matcher(note).find();
        boolean opening = datedOpening(note, !fee && !access);
        String evidence = "추가 안내 · " + note;
        if (opening && !CLOSURE_NOTICE.matcher(note).find()) {
            addDatedOpening(into, source, field, evidence);
        } else if (days) {
            into.add(observation(source, field, evidence, Condition.CLOSED_DAY));
        }
        if (hours || ((days || opening) && !access && CLOCK_TIME.matcher(note).find()
                && (!fee || OPENING_STATEMENT.matcher(note).find()))) {
            into.add(observation(source, field, evidence, Condition.HOURS));
        }
        if (access || (!days && !opening && !hours && !fee && (operatingPeriod || CLOCK_TIME.matcher(note).find()))) {
            into.add(observation(source, field, evidence, Condition.OTHER_LIMIT));
        }
    }

    private boolean datedOpening(String text, boolean allowTimetable) {
        return CALENDAR.matcher(text).find() && (HOURS_NOTE.matcher(text).find() || OPENING_STATEMENT.matcher(text).find()
                || SPECIAL_OPENING.matcher(text).find()
                || (allowTimetable && SCHEDULE_TIME.matcher(text).find()));
    }

    private void addDatedOpening(List<Observation> into, String source, JsonNode field, String text) {
        var base = observation(source, field, text, Condition.CLOSED_DAY);
        into.add(new Observation(base.condition(), base.text(), base.source(), base.checkedAt(), OpeningCalendar.from(text)));
    }

    private void add(List<Observation> into, String source, JsonNode values, JsonNode metadata,
                     String key, Condition condition) {
        var value = values.path(key);
        if (value.isString() && !value.asText().isBlank()) {
            into.add(observation(source, metadata.path(key), value.asText().strip(), condition));
        }
    }

    private Observation observation(String source, JsonNode field, String text, Condition condition) {
        Instant at = null;
        if ("VALUE".equals(field.path("state").asText())) {
            try {
                at = Instant.parse(field.path("checkedAt").asText(""));
            } catch (DateTimeParseException ignored) {
                // A value without a valid observation time cannot support a decision.
            }
        }
        return new Observation(condition, text, source, at);
    }
}
