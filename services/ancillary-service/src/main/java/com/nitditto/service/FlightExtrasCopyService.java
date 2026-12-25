package com.nitditto.service;

import com.nitditto.payload.request.FlightCopyRequest;
import com.nitditto.payload.response.FlightExtrasCopyResponse;
import java.util.UUID;

public interface FlightExtrasCopyService {

    FlightExtrasCopyResponse copyExtras(UUID userId, FlightCopyRequest request);
}
