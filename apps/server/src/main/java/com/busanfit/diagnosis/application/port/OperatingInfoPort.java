package com.busanfit.diagnosis.application.port;

import com.busanfit.diagnosis.domain.DiagnosisContext.Place;
import com.busanfit.diagnosis.domain.OperatingInfo;
import java.time.Instant;

public interface OperatingInfoPort {
    OperatingInfo find(String placeId, Place place, Instant assessedAt);
}
