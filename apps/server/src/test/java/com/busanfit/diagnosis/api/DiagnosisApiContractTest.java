package com.busanfit.diagnosis.api;

import static com.busanfit.diagnosis.domain.DiagnosisFixtures.COORDINATE;
import static com.busanfit.diagnosis.domain.DiagnosisFixtures.known;
import static com.busanfit.diagnosis.domain.DiagnosisFixtures.unknown;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.busanfit.diagnosis.application.port.TourismPort;
import com.busanfit.diagnosis.domain.DiagnosisContext;
import com.busanfit.global.external.tmap.TmapApiException;
import com.busanfit.global.external.tmap.TmapClient;
import com.busanfit.global.external.tmap.dto.TmapCarRouteResult;
import com.busanfit.global.external.tmap.dto.TmapRouteCoordinate;
import com.busanfit.global.security.JwtProvider;
import com.busanfit.user.User;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class DiagnosisApiContractTest {
    @Autowired private MockMvc mvc;
    @Autowired private JwtProvider jwt;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private TourismPort tourism;
    @MockitoBean private TmapClient tmap;
    private String token;

    @BeforeEach
    void setUp() {
        token = jwt.generateAccessToken(User.builder().id(11L).email("diagnosis-fixture@example.test").nickname("fixture").build());
        when(tourism.findPlace(anyString())).thenReturn(known(new DiagnosisContext.Place("관광지", COORDINATE, known("26"))));
        when(tmap.getCarRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenReturn(
                new TmapCarRouteResult(61, 2, 100, List.of(new TmapRouteCoordinate(35, 129)), "secret raw response"));
    }

    @Test
    void authenticationMatchesExistingDiagnosisEndpoint() throws Exception {
        mvc.perform(post("/api/v2/planner/diagnose").contentType(MediaType.APPLICATION_JSON).content(request()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(tourism, tmap);
    }

    @Test
    void searchIdFinalStayCustomActivitiesAndRouteSnapshotSurviveApi() throws Exception {
        String result = diagnose(request()).andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("POSSIBLE"))
                .andExpect(jsonPath("$.verificationStatus").value("PARTIAL"))
                .andExpect(jsonPath("$.feasible").doesNotExist())
                .andExpect(jsonPath("$.schedule.totalStaySeconds").value(6000))
                .andExpect(jsonPath("$.schedule.totalTravelSeconds").value(61))
                .andExpect(jsonPath("$.schedule.requiredSeconds").value(6061))
                .andExpect(jsonPath("$.schedule.stops[0].activitySeconds").value(8400))
                .andExpect(jsonPath("$.schedule.stops[0].placeId").value("tourapi-1997221"))
                .andExpect(jsonPath("$.schedule.stops[0].departure").value("2026-10-26T10:41:01+09:00"))
                .andExpect(jsonPath("$.schedule.segments[0].route.value.seconds").value(61))
                .andExpect(jsonPath("$.schedule.segments[0].route.value.coordinates[0].latitude").value(35))
                .andReturn().getResponse().getContentAsString();
        assertThat(result).doesNotContain("secret raw response", "rawResponse", "estimatedStayMinutes");
    }

    @Test
    void travelFailureProducesUndeterminedWhileKnownOverrunStillWins() throws Exception {
        when(tmap.getCarRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenThrow(new TmapApiException("secret"));
        diagnose(request()).andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("UNDETERMINED"))
                .andExpect(jsonPath("$.verificationStatus").value("PARTIAL"))
                .andExpect(jsonPath("$.schedule.calculationComplete").value(false))
                .andExpect(jsonPath("$.schedule.requiredSeconds").isEmpty());
        diagnose(request().replace("6000", "18000")).andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("ADJUSTMENT_REQUIRED"))
                .andExpect(jsonPath("$.schedule.remainingSeconds").isEmpty());
    }

    @Test
    void knownElapsedTimeAndRemainingStayProveOverrunWhileExactTotalsRemainUnknown() throws Exception {
        when(tmap.getCarRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(new TmapCarRouteResult(9000, 150, 100,
                        List.of(new TmapRouteCoordinate(35, 129)), "raw"))
                .thenThrow(new TmapApiException("second route unavailable"));
        diagnose("""
                {"travelDate":"2026-10-26","startTime":"09:00","endTime":"12:00",
                 "timeZone":"Asia/Seoul","transportMode":"CAR",
                 "departure":{"name":"부산역","latitude":35.1151,"longitude":129.0414},
                 "stops":[{"placeId":"tourapi-1","plannedStaySeconds":1800,"activities":[]},
                          {"placeId":"tourapi-2","plannedStaySeconds":1800,"activities":[]}]}
                """).andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("ADJUSTMENT_REQUIRED"))
                .andExpect(jsonPath("$.verificationStatus").value("PARTIAL"))
                .andExpect(jsonPath("$.schedule.calculationComplete").value(false))
                .andExpect(jsonPath("$.schedule.requiredSeconds").isEmpty())
                .andExpect(jsonPath("$.schedule.remainingSeconds").isEmpty())
                .andExpect(jsonPath("$.schedule.stops[0].departure").value("2026-10-26T12:00:00+09:00"))
                .andExpect(jsonPath("$.schedule.stops[1].departure").isEmpty());
    }

    @Test
    void placeLookupFailureIsNotInvalidInputOrSafeAndSkipsUnknownCoordinates() throws Exception {
        when(tourism.findPlace(anyString())).thenReturn(unknown("장소 확인 중 외부 장애"));
        diagnose(request()).andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("UNDETERMINED"))
                .andExpect(jsonPath("$.verificationStatus").value("UNKNOWN"));
        verifyNoInteractions(tmap);
    }

    @Test
    void confirmedMissingPlaceIs400BeforeRouteCalls() throws Exception {
        when(tourism.findPlace(anyString())).thenThrow(new IllegalArgumentException("존재하지 않는 관광지 ID입니다."));
        diagnose(request()).andExpect(status().isBadRequest());
        verifyNoInteractions(tmap);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.5", "\"6000\"", "null", "9223372036854775808"})
    void invalidOrCoercedStayIsRejectedBeforeExternalCalls(String seconds) throws Exception {
        diagnose(request().replace("6000", seconds)).andExpect(status().isBadRequest());
        verifyNoInteractions(tourism, tmap);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-02-30", "2026-1-01", "0000-01-01"})
    void invalidDateIs400BeforeExternalCalls(String date) throws Exception {
        diagnose(request().replace("2026-10-26", date)).andExpect(status().isBadRequest());
        verifyNoInteractions(tourism, tmap);
    }

    @Test
    void malformedRequestAndInvalidActivityNeverCallProviders() throws Exception {
        List<String> invalid = List.of("{}", request().replace("09:00", "9:00"),
                request().replace("Asia/Seoul", "UTC"), request().replace("CAR", "WALK"),
                request().replace("tourapi-1997221", "place-haeundae-beach"), request().replace("35.1151", "91"),
                request().replace("\"photo\"", "\"unsupported\""),
                request().replace("\"durationSeconds\":4500", "\"durationSeconds\":0"),
                request().replace("{\"code\":\"rest\",\"durationSeconds\":2700}", "{\"code\":\"rest\"}"),
                request().replace("{\"code\":\"photo\"}", "{\"code\":\"photo\",\"durationSeconds\":60}"),
                request().replace("{\"code\":\"photo\"}", "{\"code\":\"rest\",\"durationSeconds\":60}"));
        for (String body : invalid) {
            clearInvocations(tourism, tmap);
            diagnose(body).andExpect(status().isBadRequest());
            verifyNoInteractions(tourism, tmap);
        }
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Sql(statements = {
        "CREATE TABLE tourapi_place(content_id VARCHAR,name VARCHAR,address VARCHAR,latitude DOUBLE,longitude DOUBLE,region_code VARCHAR,details VARCHAR,field_status VARCHAR)",
        "CREATE TABLE place_link(content_id VARCHAR,uc_seq VARCHAR,status VARCHAR)",
        "CREATE TABLE busan_attraction(uc_seq VARCHAR,region_code VARCHAR,details VARCHAR,field_status VARCHAR)"
    })
    @Sql(statements = {"DROP TABLE place_link", "DROP TABLE busan_attraction", "DROP TABLE tourapi_place"},
            executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
    private @interface StoredPlaceTables { }

    @Test
    @StoredPlaceTables
    void storedClosureReachesApiAndOnlyAnActiveLocalLinkCanContradictIt() throws Exception {
        var now = java.time.Instant.now().minusSeconds(1);
        String states = """
                {"closedDays":{"state":"VALUE","checkedAt":"%s"},"hoursText":{"state":"VALUE","checkedAt":"%s"}}
                """.formatted(now, now);
        jdbc.update("INSERT INTO tourapi_place VALUES ('1997221','관광지','주소',35,129,'26',?,?)",
                "{\"closedDays\":\"매주 월요일\",\"hoursText\":\"09:00~18:00\"}", states);
        jdbc.update("INSERT INTO busan_attraction VALUES ('2','26',?,?)", "{\"closedDays\":\"연중무휴\"}", states);
        when(tourism.findPlace(anyString())).thenReturn(known(new DiagnosisContext.Place("관광지", COORDINATE,
                known("26"), "주소")));
        diagnose(request()).andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("ADJUSTMENT_REQUIRED"))
                .andExpect(jsonPath("$.ruleResults[?(@.ruleId=='OPERATING_HOURS' && @.outcome=='ADJUSTMENT_REQUIRED')]").isNotEmpty());
        jdbc.update("INSERT INTO place_link VALUES ('1997221','2','CONNECTED')");
        diagnose(request()).andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("POSSIBLE"))
                .andExpect(jsonPath("$.coverage[?(@.ruleId=='OPERATING_HOURS' && @.evaluationStatus=='UNVERIFIABLE')]").isNotEmpty());
        jdbc.update("UPDATE tourapi_place SET latitude=35.00001");
        diagnose(request()).andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("ADJUSTMENT_REQUIRED"));
        jdbc.update("UPDATE tourapi_place SET latitude=35");
        jdbc.update("UPDATE place_link SET status='REVIEW_REQUIRED'");
        diagnose(request()).andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("ADJUSTMENT_REQUIRED"));
    }

    @StoredPlaceTables
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "매주 월요일 | 휴관 예외 | 12월 7일 정상 운영 | UNVERIFIABLE | PASS | POSSIBLE",
        "연중무휴 | 한국어안내서비스 | [숲 해설]- 운영기간 4월~10월 월요일~토요일- 10:00~12:00 / 13:00~15:00 | EVALUATED | PASS | POSSIBLE",
        "매주 월요일 | 한국어안내서비스 | [숲 해설] 10:00~12:00. 단 전시원은 12월 7일 정상 운영 | UNVERIFIABLE | PASS | POSSIBLE",
        "매주 월요일 | 입장 안내 | 입장 마감 11:00 | EVALUATED | PASS | ADJUSTMENT_REQUIRED",
        "연중무휴 | 운영시간 변경 | 12월 7일 단축 운영 09:00~12:00 | EVALUATED | UNKNOWN | POSSIBLE",
        "매주 월요일 | 개방시간 변경 | 12월 7일(월) 10:00~16:00 | UNVERIFIABLE | UNKNOWN | POSSIBLE",
        "매주 월요일 | 특별 개방 | 12월 1일, 7일 10:00~16:00 | UNVERIFIABLE | UNKNOWN | POSSIBLE",
        "매주 월요일 | 특별 개방 | 월 및 수요일 특별 개방 | UNVERIFIABLE | PASS | POSSIBLE",
        "매주 월요일 | 특별 개방 | 화요일 제외 매일 특별 개방 | UNVERIFIABLE | PASS | POSSIBLE",
        "연중무휴 | 입장료 | [주말/공휴일] 일반 18,000원 | EVALUATED | PASS | POSSIBLE",
        "연중무휴 | 시설이용료 | 찜질방 주말, 공휴일, 평일 21:00 이후 13,000원 | EVALUATED | PASS | POSSIBLE",
        "매주 월요일 | 입장료 | 공휴일 18,000원. 단 12월 7일 정상 운영 | UNVERIFIABLE | PASS | POSSIBLE",
        "연중무휴 | 입장료 | 공휴일 18,000원. 단 설 당일 휴관 | UNVERIFIABLE | PASS | POSSIBLE",
        "매주 월요일 | 운영 안내 | 공휴일 개방 | UNVERIFIABLE | PASS | POSSIBLE"
    })
    void evaluatesNotesOnlyAgainstAffectedVisitConditions(String closed, String title, String body,
            String closedStatus, String hours, String decision) throws Exception {
        var now = java.time.Instant.now().minusSeconds(1);
        var metadata = Map.of("state", "VALUE", "checkedAt", now.toString());
        var json = new ObjectMapper();
        String details = json.writeValueAsString(Map.of("closedDays", closed, "hoursText", "상시 개방",
                "additionalInformation", List.of(Map.of("name", title, "text", body))));
        String states = json.writeValueAsString(Map.of("closedDays", metadata, "hoursText", metadata,
                "additionalInformation", metadata));
        jdbc.update("INSERT INTO tourapi_place VALUES ('1997221','관광지','주소',35,129,'26',?,?)", details, states);
        when(tourism.findPlace(anyString())).thenReturn(known(new DiagnosisContext.Place("관광지", COORDINATE,
                known("26"), "주소")));
        var response = diagnose(request().replace("2026-10-26", "2026-12-07").replace("09:00", "11:58")
                .replace("13:00", "16:00").replace("\"plannedStaySeconds\"", "\"plannedVisitTime\":\"12:00\",\"plannedStaySeconds\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value(decision))
                .andExpect(jsonPath("$.ruleResults[?(@.condition=='CLOSED_DAY' && @.evaluationStatus=='"
                        + closedStatus + "')]").isNotEmpty())
                .andExpect(jsonPath("$.ruleResults[?(@.condition=='HOURS' && @.evaluationStatus=='"
                        + ("PASS".equals(hours) ? "EVALUATED" : "UNVERIFIABLE") + "')]").isNotEmpty());
        response.andExpect(jsonPath("$.ruleResults[?(@.condition=='OTHER_LIMIT')]")
                .value(org.hamcrest.Matchers.hasSize(title.equals("입장 안내") ? 1 : 0)));
    }

    @StoredPlaceTables
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "구덕문화공원 | - 하절기(3월~10월) 09:00~18:00- 동절기(11월~2월) 09:00~17:00 | 화~일요일 09:00 ~ 17:00 | ADJUSTMENT_REQUIRED",
        "삼진어묵 체험·역사과학관 | 09:00~18:00 (휴게시간 12:00~13:00)※ 사전 예약제 운영 (전달 첫째 주 화요일 오전 9시 예약 오픈) | | ADJUSTMENT_REQUIRED",
        "자료 | 월요일 09:00 예약 접수 / 일반 관람 10:00~18:00 | | ADJUSTMENT_REQUIRED",
        "자료 | 예약 접수: 매주 월요일 09:00 / 일반 관람 10:00~18:00 | | ADJUSTMENT_REQUIRED",
        "자료 | 12월 14일(월) 특별 개방 10:00~16:00 | | ADJUSTMENT_REQUIRED",
        "자료 | 12월 1일, 7일 특별 개방 10:00~16:00 | | UNVERIFIABLE",
        "자료 | 토~월요일 09:00~17:00 | | UNVERIFIABLE",
        "자료 | 월 및 수요일 특별 개방 | | UNVERIFIABLE",
        "자료 | 화요일 제외 매일 특별 개방 | | UNVERIFIABLE",
        "자료 | 화요일 09:00 예약 오픈 ※ 12월 7일 특별 개방 10:00~16:00 | | UNVERIFIABLE"
    })
    void mondayClosureIsQualifiedOnlyByOpeningForThatVisit(String name, String hours, String localHours,
                                                            String expected) throws Exception {
        var json = new ObjectMapper();
        var at = Map.of("state", "VALUE", "checkedAt", java.time.Instant.now().minusSeconds(1).toString());
        String states = json.writeValueAsString(Map.of("closedDays", at, "hoursText", at));
        String details = json.writeValueAsString(Map.of("closedDays", "매주 월요일", "hoursText", hours));
        jdbc.update("INSERT INTO tourapi_place VALUES ('1997221',?,'주소',35,129,'26',?,?)", name, details, states);
        if (localHours != null) {
            jdbc.update("INSERT INTO busan_attraction VALUES ('2','26',?,?)",
                    json.writeValueAsString(Map.of("closedDays", "매주 월요일", "hoursText", localHours)), states);
            jdbc.update("INSERT INTO place_link VALUES ('1997221','2','CONNECTED')");
        }
        when(tourism.findPlace(anyString())).thenReturn(known(new DiagnosisContext.Place(name, COORDINATE,
                known("26"), "주소")));
        boolean closed = expected.equals("ADJUSTMENT_REQUIRED");
        diagnose(request().replace("2026-10-26", "2026-12-07")).andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value(closed ? "ADJUSTMENT_REQUIRED" : "POSSIBLE"))
                .andExpect(jsonPath("$.ruleResults[?(@.condition=='CLOSED_DAY' && "
                        + (closed ? "@.outcome=='ADJUSTMENT_REQUIRED'" : "@.evaluationStatus=='UNVERIFIABLE'") + ")]").isNotEmpty())
                .andExpect(jsonPath("$.ruleResults[?(@.condition=='HOURS' && @.evaluationStatus=='UNVERIFIABLE')]").isNotEmpty());
    }

    private ResultActions diagnose(String body) throws Exception {
        return mvc.perform(post("/api/v2/planner/diagnose").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void elevenStopsAre400BeforeExternalCallsWhileTenStopsAreDiagnosed() throws Exception {
        diagnose(stops(11)).andExpect(status().isBadRequest());
        verifyNoInteractions(tourism, tmap);
        diagnose(stops(10)).andExpect(status().isOk()).andExpect(jsonPath("$.schedule.stops.length()").value(10));
    }

    private String stops(int count) {
        var stops = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            stops.append(i == 1 ? "" : ",").append("{\"placeId\":\"tourapi-").append(i)
                    .append("\",\"plannedStaySeconds\":600,\"activities\":[]}");
        }
        return """
                {"travelDate":"2026-10-26","startTime":"09:00","endTime":"21:00",
                 "timeZone":"Asia/Seoul","transportMode":"CAR",
                 "departure":{"name":"부산역","latitude":35.1151,"longitude":129.0414},
                 "stops":[%s]}
                """.formatted(stops);
    }

    private String request() {
        return """
                {"travelDate":"2026-10-26","startTime":"09:00","endTime":"13:00",
                 "timeZone":"Asia/Seoul","transportMode":"CAR",
                 "departure":{"name":"부산역","latitude":35.1151,"longitude":129.0414},
                 "stops":[{"placeId":"tourapi-1997221","plannedStaySeconds":6000,
                 "activities":[{"code":"photo"},{"code":"rest","durationSeconds":2700},{"code":"other","durationSeconds":4500}]}]}
                """;
    }
}
