package com.nitditto.service.impl;

import com.nitditto.payload.request.ImageUploadRequest;
import com.nitditto.payload.response.ImageUploadResponse;
import com.nitditto.storage.R2ImageSigner;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.AirlineMapper;
import com.nitditto.model.Airline;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.request.AirlineRequest;
import com.nitditto.payload.response.AirlineDropDownItem;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.repository.AircraftRepository;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.repository.spec.AirlineSpecs;
import com.nitditto.service.AdminAirlineAction;
import com.nitditto.service.AirlineService;
import java.time.Clock;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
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
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final R2ImageSigner imageSigner;

  @Override
  public ImageUploadResponse createLogoUpload(final UUID ownerId, final ImageUploadRequest request) {
    final Airline airline = AirlineWriteAccess.requireWritable(this.airlineRepository.findByOwnerId(ownerId)
        .orElseThrow(() -> new ResourceNotFoundException("Airline", "ownerId", ownerId)));
    return this.imageSigner.sign("airlines/" + airline.getId(), request);
  }

  @Override
  @Transactional
  public AirlineResponse createAirline(final AirlineRequest airlineRequest, final UUID ownerId) {
    // Mọi chỗ đọc "hãng của tôi" (findByOwnerId) giả định mỗi chủ hãng có đúng một hãng.
    if (this.airlineRepository.existsByOwnerId(ownerId)) {
      throw new BusinessException("This owner already has an airline");
    }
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
  public Map<UUID, AirlineResponse> getAirlinesByOwnerIds(final List<UUID> ownerIds) {
    return this.airlineRepository.findByOwnerIdIn(ownerIds).stream()
        .collect(Collectors.toMap(Airline::getOwnerId, AirlineMapper::toResponse, (first, second) -> first));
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
  public AirlineResponse changeStatusByAdmin(final UUID airlineId, final AdminAirlineAction action,
      final String reason, final UUID actorId) {
    if (action.requiresReason() && (reason == null || reason.isBlank())) {
      throw new BusinessException("Reason is required to " + action.name().toLowerCase() + " an airline");
    }
    final Airline airline = this.airlineRepository.findById(airlineId)
        .orElseThrow(() -> new ResourceNotFoundException("Airline", "id", airlineId));
    final AirlineStatus previous = airline.getStatus();
    if (!action.allowedFrom(previous)) {
      throw new BusinessException("Cannot " + action.name().toLowerCase() + " an airline that is " + previous);
    }
    airline.setStatus(action.target());
    final Map<String, String> detail = new LinkedHashMap<>();
    detail.put("from", previous.name());
    detail.put("to", action.target().name());
    if (reason != null && !reason.isBlank()) {
      detail.put("reason", reason.strip());
    }
    // Chỉ ADMIN gọi được (gateway), nên vai trò người thực hiện cố định.
    this.events.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
        action.auditAction(), "AIRLINE", airlineId, airlineId, detail));
    return AirlineMapper.toResponse(this.airlineRepository.save(airline));
  }

  @Override
  public List<UUID> getLockedAirlineIds() {
    return this.airlineRepository.findIdsByStatusIn(
        Arrays.stream(AirlineStatus.values()).filter(AirlineStatus::isLocked).toList());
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
