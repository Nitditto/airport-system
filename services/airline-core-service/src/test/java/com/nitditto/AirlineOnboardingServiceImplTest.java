package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.UserClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Airline;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.request.AdminCreateAirlineRequest;
import com.nitditto.payload.request.AirlineRequest;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.impl.AirlineOnboardingServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class AirlineOnboardingServiceImplTest {

  @Mock
  private AirlineRepository airlineRepository;
  @Mock
  private UserClient userClient;
  @Mock
  private ApplicationEventPublisher events;
  @Spy
  private Clock clock = Clock.fixed(Instant.parse("2026-12-24T01:00:00Z"), ZoneOffset.UTC);
  @InjectMocks
  private AirlineOnboardingServiceImpl service;

  private final UUID ownerId = UUID.randomUUID();
  private final UUID actorId = UUID.randomUUID();

  private AdminCreateAirlineRequest request() {
    final AirlineRequest airline = new AirlineRequest();
    airline.setIataCode("QH");
    airline.setIcaoCode("BAV");
    airline.setName("Bamboo Airways");
    return new AdminCreateAirlineRequest(this.ownerId, airline);
  }

  private void ownerIs(final UserRole role, final UserStatus status) {
    final UserDTO owner = UserDTO.builder().id(this.ownerId).role(role).status(status).build();
    when(this.userClient.getUsersByIds(List.of(this.ownerId)))
        .thenReturn(ApiResponse.success(Map.of(this.ownerId, owner)));
  }

  @Test
  void createsActiveAirlineForOwner_andRecordsAudit() {
    this.ownerIs(UserRole.ROLE_AIRLINE_OWNER, UserStatus.ACTIVE);
    when(this.airlineRepository.save(any(Airline.class))).thenAnswer(call -> {
      final Airline saved = call.getArgument(0);
      saved.setId(UUID.randomUUID());
      return saved;
    });

    final AirlineResponse response = this.service.createForOwner(this.request(), this.actorId);

    assertThat(response.getStatus()).isEqualTo(AirlineStatus.ACTIVE);
    assertThat(response.getOwnerId()).isEqualTo(this.ownerId);
    final ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    verify(this.events).publishEvent(captor.capture());
    final AuditEvent event = (AuditEvent) captor.getValue();
    assertThat(event.action()).isEqualTo("AIRLINE_CREATED");
    assertThat(event.actorId()).isEqualTo(this.actorId);
    assertThat(event.resourceId()).isEqualTo(response.getId());
    assertThat(event.detail()).containsEntry("ownerId", this.ownerId.toString()).containsEntry("iataCode", "QH");
  }

  @Test
  void unknownUser_isNotFound() {
    when(this.userClient.getUsersByIds(List.of(this.ownerId))).thenReturn(ApiResponse.success(Map.of()));

    assertThatThrownBy(() -> this.service.createForOwner(this.request(), this.actorId))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.airlineRepository, never()).save(any(Airline.class));
  }

  @Test
  void nonOwnerAndLockedOwner_areRejected() {
    this.ownerIs(UserRole.ROLE_USER, UserStatus.ACTIVE);
    assertThatThrownBy(() -> this.service.createForOwner(this.request(), this.actorId))
        .isInstanceOf(BusinessException.class).hasMessageContaining("not an airline owner");

    this.ownerIs(UserRole.ROLE_AIRLINE_OWNER, UserStatus.LOCKED);
    assertThatThrownBy(() -> this.service.createForOwner(this.request(), this.actorId))
        .isInstanceOf(BusinessException.class).hasMessageContaining("locked");
    verify(this.airlineRepository, never()).save(any(Airline.class));
  }

  @Test
  void ownerWithAnAirline_isRejected() {
    this.ownerIs(UserRole.ROLE_AIRLINE_OWNER, UserStatus.ACTIVE);
    when(this.airlineRepository.existsByOwnerId(this.ownerId)).thenReturn(true);

    assertThatThrownBy(() -> this.service.createForOwner(this.request(), this.actorId))
        .isInstanceOf(BusinessException.class).hasMessageContaining("already has an airline");
    verify(this.airlineRepository, never()).save(any(Airline.class));
  }

  @Test
  void duplicateCodes_areRejected() {
    this.ownerIs(UserRole.ROLE_AIRLINE_OWNER, UserStatus.ACTIVE);
    when(this.airlineRepository.existsByIataCode("QH")).thenReturn(true);
    assertThatThrownBy(() -> this.service.createForOwner(this.request(), this.actorId))
        .isInstanceOf(BusinessException.class).hasMessageContaining("IATA");

    when(this.airlineRepository.existsByIataCode("QH")).thenReturn(false);
    when(this.airlineRepository.existsByIcaoCode("BAV")).thenReturn(true);
    assertThatThrownBy(() -> this.service.createForOwner(this.request(), this.actorId))
        .isInstanceOf(BusinessException.class).hasMessageContaining("ICAO");
    verify(this.airlineRepository, never()).save(any(Airline.class));
  }
}
