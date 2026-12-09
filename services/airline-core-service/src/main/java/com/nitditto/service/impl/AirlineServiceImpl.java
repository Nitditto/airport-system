package com.nitditto.service.impl;

import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.AirlineMapper;
import com.nitditto.model.Airline;
import com.nitditto.payload.request.AirlineRequest;
import com.nitditto.payload.response.AirlineDropDownItem;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.repository.AircraftRepository;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.repository.spec.AirlineSpecs;
import com.nitditto.service.AirlineService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AirlineServiceImpl implements AirlineService {

  private final AirlineRepository airlineRepository;
  private final AircraftRepository aircraftRepository;

  @Override
  @Transactional
  public AirlineResponse createAirline(final AirlineRequest airlineRequest, final UUID ownerId) {
    final Airline airline = AirlineMapper.toEntity(airlineRequest, ownerId);
    final Airline savedAirline = this.airlineRepository.save(airline);

    return AirlineMapper.toResponse(savedAirline);
  }

  @Override
  public AirlineResponse getAirlineByOwner(final UUID ownerId) {
    final Airline airline = this.airlineRepository.findByOwnerId(ownerId)
        .orElseThrow(() -> new ResourceNotFoundException("Airline", "ownerId", ownerId));

    return AirlineMapper.toResponse(airline);
  }

  @Override
  public AirlineResponse getAirlineById(final UUID airlineId) {
    final Airline airline = this.airlineRepository.findById(airlineId)
        .orElseThrow(() -> new ResourceNotFoundException("Airline", "id", airlineId));

    return AirlineMapper.toResponse(airline);
  }

  @Override
  public Map<UUID, AirlineResponse> getAirlinesByIds(final List<UUID> ids) {
    return this.airlineRepository.findAllById(ids).stream()
        .collect(Collectors.toMap(Airline::getId, AirlineMapper::toResponse));
  }

  @Override
  public Page<AirlineResponse> getAllAirlines(final AirlineStatus status, final String q, final Pageable pageable) {
    return this.airlineRepository.findAll(Specification.where(AirlineSpecs.status(status)).and(AirlineSpecs.matches(q)),
        pageable).map(AirlineMapper::toResponse);
  }

  @Override
  @Transactional
  public AirlineResponse updateAirline(final AirlineRequest airlineRequest, final UUID ownerId) {
    final Airline airline = AirlineWriteAccess.requireWritable(this.airlineRepository.findByOwnerId(ownerId)
        .orElseThrow(() -> new ResourceNotFoundException("Airline", "ownerId", ownerId)));

    AirlineMapper.updateEntity(airline, airlineRequest);
    final Airline savedAirline = this.airlineRepository.save(airline);
    return AirlineMapper.toResponse(savedAirline);
  }

  @Override
  @Transactional
  public void deleteAirline(final UUID id, final UUID ownerId) {
    final Airline airline = this.airlineRepository.findByOwnerId(ownerId)
        .filter(owned -> owned.getId().equals(id))
        .map(AirlineWriteAccess::requireWritable)
        .orElseThrow(() -> new ResourceNotFoundException("Airline", "id", id));

    // Gỡ @ManyToOne khỏi Aircraft đồng nghĩa mất luôn FK constraint thật ở MySQL từng chặn
    // việc này - phải tự kiểm tra để tránh Aircraft mồ côi trỏ vào airlineId không còn tồn tại.
    if (!this.aircraftRepository.findByAirlineId(airline.getId()).isEmpty()) {
      throw new BusinessException("Cannot delete airline that still has aircraft");
    }

    this.airlineRepository.delete(airline);
  }

  @Override
  @Transactional
  public AirlineResponse changeStatusByAdmin(final UUID airlineId, final AirlineStatus status) {
    final Airline airline = this.airlineRepository.findById(airlineId)
        .orElseThrow(() -> new ResourceNotFoundException("Airline", "id", airlineId));
    airline.setStatus(status);
    final Airline updatedAirline = this.airlineRepository.save(airline);
    return AirlineMapper.toResponse(updatedAirline);
  }

  @Override
  public List<AirlineDropDownItem> getAirlineDropDown() {
    return this.airlineRepository.findByStatus(AirlineStatus.ACTIVE)
        .stream()
        .map(a -> AirlineDropDownItem.builder()
            .id(a.getId())
            .iataCode(a.getIataCode())
            .icaoCode(a.getIcaoCode())
            .name(a.getName())
            .logoUrl(a.getLogoUrl())
            .build()).toList();
  }
}
