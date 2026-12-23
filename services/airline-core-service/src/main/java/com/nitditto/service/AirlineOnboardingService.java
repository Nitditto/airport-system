package com.nitditto.service;

import com.nitditto.payload.request.AdminCreateAirlineRequest;
import com.nitditto.payload.response.AirlineResponse;
import java.util.UUID;

public interface AirlineOnboardingService {

  AirlineResponse createForOwner(AdminCreateAirlineRequest request, UUID actorId);
}
