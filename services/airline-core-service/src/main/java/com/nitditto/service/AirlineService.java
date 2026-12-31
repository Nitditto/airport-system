package com.nitditto.service;

import com.nitditto.payload.request.ImageUploadRequest;
import com.nitditto.payload.response.ImageUploadResponse;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.payload.request.AirlineRequest;
import com.nitditto.payload.response.AirlineDropDownItem;
import com.nitditto.payload.response.AirlineResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface AirlineService {

  ImageUploadResponse createLogoUpload(UUID ownerId, ImageUploadRequest request);

  AirlineResponse createAirline(AirlineRequest airlineRequest, UUID ownerId);

  AirlineResponse getAirlineByOwner(UUID ownerId);

  AirlineResponse getAirlineById(UUID airlineId);

  Map<UUID, AirlineResponse> getAirlinesByIds(List<UUID> ids);

  Map<UUID, AirlineResponse> getAirlinesByOwnerIds(List<UUID> ownerIds);

  Page<AirlineResponse> getAllAirlines(AirlineStatus status, String q, Pageable pageable);

  AirlineResponse updateAirline(AirlineRequest airlineRequest, UUID ownerId);

  void deleteAirline(UUID id, UUID ownerId);

  AirlineResponse changeStatusByAdmin(UUID airlineId, AdminAirlineAction action, String reason, UUID actorId);

  List<AirlineDropDownItem> getAirlineDropDown();

  List<UUID> getLockedAirlineIds();

}
