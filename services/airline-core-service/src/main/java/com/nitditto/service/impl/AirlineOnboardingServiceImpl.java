package com.nitditto.service.impl;

import com.nitditto.client.UserClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.AirlineMapper;
import com.nitditto.model.Airline;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.request.AdminCreateAirlineRequest;
import com.nitditto.payload.request.AirlineRequest;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.AirlineOnboardingService;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
// Có gọi HTTP sang user-service nên không bọc transaction; bước ghi là một save() đơn.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class AirlineOnboardingServiceImpl implements AirlineOnboardingService {

  private final AirlineRepository airlineRepository;
  private final UserClient userClient;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Override
  public AirlineResponse createForOwner(final AdminCreateAirlineRequest request, final UUID actorId) {
    final UUID ownerId = request.ownerId();
    final AirlineRequest data = request.airline();
    this.requireUsableOwner(ownerId);
    if (this.airlineRepository.existsByOwnerId(ownerId)) {
      throw new BusinessException("This owner already has an airline");
    }
    if (this.airlineRepository.existsByIataCode(data.getIataCode())) {
      throw new BusinessException("IATA code is already used by another airline");
    }
    if (this.airlineRepository.existsByIcaoCode(data.getIcaoCode())) {
      throw new BusinessException("ICAO code is already used by another airline");
    }
    final Airline airline = AirlineMapper.toEntity(data, ownerId);
    // Admin tạo hộ là hãng đã được duyệt, khác hãng owner tự đăng ký (PENDING).
    airline.setStatus(AirlineStatus.ACTIVE);
    final Airline saved = this.airlineRepository.save(airline);
    this.events.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
        "AIRLINE_CREATED", "AIRLINE", saved.getId(), saved.getId(),
        Map.of("ownerId", ownerId.toString(), "name", saved.getName(), "iataCode", saved.getIataCode())));
    log.info("Admin created airline airlineId={} ownerId={} actorId={}", saved.getId(), ownerId, actorId);
    return AirlineMapper.toResponse(saved);
  }

  private void requireUsableOwner(final UUID ownerId) {
    final UserDTO owner = this.userClient.getUsersByIds(List.of(ownerId)).getData().get(ownerId);
    if (owner == null) {
      throw new ResourceNotFoundException("User", "id", ownerId);
    }
    if (owner.getRole() != UserRole.ROLE_AIRLINE_OWNER) {
      throw new BusinessException("User is not an airline owner");
    }
    if (owner.getStatus() == UserStatus.LOCKED) {
      throw new BusinessException("Owner account is locked");
    }
  }
}
