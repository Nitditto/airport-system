package com.nitditto.service;

import com.nitditto.payload.request.FlightCopyRequest;
import com.nitditto.payload.response.FareCopyResponse;
import java.util.UUID;

public interface FareCopyService {

    FareCopyResponse copyFares(UUID userId, FlightCopyRequest request);
}
