package com.nitditto.service;

import java.util.List;
import java.util.UUID;

import com.nitditto.payload.request.AncillaryRequest;
import com.nitditto.payload.response.AncillaryResponse;

public interface AncillaryService {
  AncillaryResponse createAncillary(UUID userId, AncillaryRequest request);

  AncillaryResponse getById(UUID id);

  List<AncillaryResponse> getByAirlineId(UUID airlineId);

  AncillaryResponse updateAncillary(UUID userId, UUID id, AncillaryRequest request);

  void deleteAncillary(UUID userId, UUID id);
}
