package com.busanfit.diagnosis.application;

import com.busanfit.diagnosis.application.port.OperatingInfoPort;
import com.busanfit.diagnosis.application.port.TourismPort;
import com.busanfit.diagnosis.application.port.TravelTimePort;
import com.busanfit.diagnosis.domain.DiagnosisContext;
import com.busanfit.diagnosis.domain.DiagnosisEngine;
import com.busanfit.diagnosis.domain.DiagnosisResult;
import com.busanfit.diagnosis.domain.Evidence;
import com.busanfit.diagnosis.domain.OperatingInfo;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

@Service
public class DiagnosisService {
    private final TourismPort tourism;
    private final TravelTimePort travel;
    private final DiagnosisEngine engine;
    private final Clock clock;
    private final OperatingInfoPort operatingInfo;

    public DiagnosisService(TourismPort tourism, TravelTimePort travel, DiagnosisEngine engine, Clock diagnosisClock,
                            OperatingInfoPort operatingInfo) {
        this.operatingInfo = operatingInfo;
        this.tourism = tourism;
        this.travel = travel;
        this.engine = engine;
        this.clock = diagnosisClock;
    }

    public DiagnosisResult diagnose(DiagnosisCommand request) {
        var input = new DiagnosisInputValidator().validate(request);
        var assessedAt = clock.instant();
        var requested = input.stops();
        // 외부 조회는 서로 독립이므로 가상 스레드에서 동시에 실행한다. 결과는 방문 순서(인덱스)대로 모은다.
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            // 1단계: 모든 장소를 먼저 확인한다. 확인된 존재하지 않는 ID는 유료 경로 호출 전에 실패해야 한다.
            var places = awaitAll(requested.stream()
                    .map(s -> submit(executor, () -> tourism.findPlace(s.placeId()))).toList());

            // 2단계: 확정된 좌표로 구간 경로와 장소 운영정보를 동시에 조회한다.
            var routeFutures = new ArrayList<Future<Evidence<DiagnosisContext.Route>>>();
            var operatingFutures = new ArrayList<Future<OperatingInfo>>();
            DiagnosisContext.Coordinate from = input.departure();
            for (int i = 0; i < requested.size(); i++) {
                var place = places.get(i);
                var to = place.confirmed() ? place.value().coordinate() : null;
                var segmentFrom = from;
                if (segmentFrom == null || to == null) {
                    routeFutures.add(CompletableFuture.completedFuture(Evidence.unavailable("TMAP",
                            OffsetDateTime.now(clock), "구간 출발·도착 장소 좌표를 서버에서 확인하지 못했습니다.")));
                } else {
                    routeFutures.add(submit(executor, () -> travel.findRoute(segmentFrom, to)));
                }
                var placeId = requested.get(i).placeId();
                if (place.confirmed()) {
                    operatingFutures.add(submit(executor, () -> operatingInfo.find(placeId, place.value(), assessedAt)));
                } else {
                    operatingFutures.add(CompletableFuture.completedFuture(OperatingInfo.missing()));
                }
                from = to;
            }
            var routes = awaitAll(routeFutures);
            var operating = awaitAll(operatingFutures);

            var stops = new ArrayList<DiagnosisContext.Stop>();
            var segments = new ArrayList<DiagnosisContext.Segment>();
            for (int i = 0; i < requested.size(); i++) {
                var stop = requested.get(i);
                stops.add(new DiagnosisContext.Stop(stop.placeId(), stop.visitTime(), stop.staySeconds(),
                        stop.activitySeconds(), places.get(i), Evidence.unavailable("UNSUPPORTED", null,
                        "권장 총체류시간의 근거와 활동 포함 범위를 확인하지 못했습니다."), operating.get(i)));
                segments.add(new DiagnosisContext.Segment("segment-" + i,
                        i == 0 ? "DEPARTURE" : requested.get(i - 1).placeId(), stop.placeId(), routes.get(i)));
            }
            return engine.diagnose(new DiagnosisContext(input.start(), input.end(), input.departure(),
                    List.copyOf(stops), List.copyOf(segments)));
        }
    }

    private static <T> Future<T> submit(ExecutorService executor, Supplier<T> call) {
        return executor.submit(call::get);
    }

    /** 모든 작업을 기다린 뒤 방문 순서상 첫 실패를 원래 예외 그대로 다시 던진다(직렬 구현과 같은 오류). */
    private static <T> List<T> awaitAll(List<Future<T>> futures) {
        var results = new ArrayList<T>(futures.size());
        RuntimeException firstFailure = null;
        for (var future : futures) {
            try {
                results.add(future.get());
            } catch (ExecutionException e) {
                if (firstFailure == null) {
                    firstFailure = e.getCause() instanceof RuntimeException runtime ? runtime
                            : new IllegalStateException("진단 외부 조회 작업이 실패했습니다.", e.getCause());
                }
                results.add(null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("진단 외부 조회가 중단되었습니다.", e);
            } catch (CancellationException e) {
                throw new IllegalStateException("진단 외부 조회가 취소되었습니다.", e);
            }
        }
        if (firstFailure != null) {
            throw firstFailure;
        }
        return results;
    }
}
