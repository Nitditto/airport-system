package com.nitditto.service;

import java.util.List;
import java.util.UUID;

import com.nitditto.payload.request.ApplySeatTemplateRequest;
import com.nitditto.payload.response.AircraftSeatTemplateResponse;
import com.nitditto.payload.response.CabinClassResponse;

public interface AircraftSeatTemplateService {

    List<AircraftSeatTemplateResponse> getTemplates();

    /** Dựng hạng ghế, sơ đồ và ghế của máy bay theo mẫu; chỉ cho máy bay chưa có hạng ghế nào. */
    List<CabinClassResponse> applyTemplate(UUID userId, ApplySeatTemplateRequest request);
}
