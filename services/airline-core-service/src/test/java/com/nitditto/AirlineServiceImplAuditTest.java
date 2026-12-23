package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.UserRole;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Airline;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.repository.AircraftRepository;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.impl.AirlineServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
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
class AirlineServiceImplAuditTest {

  @Mock
  private AirlineRepository airlineRepository;
  @Mock
  private AircraftRepository aircraftRepository;
  @Mock
  private ApplicationEventPublisher events;
  @Spy
  private Clock clock = Clock.fixed(Instant.parse("2026-12-24T01:00:00Z"), ZoneOffset.UTC);
  @InjectMocks
  private AirlineServiceImpl service;

  private final UUID airlineId = UUID.randomUUID();
  private final UUID actorId = UUID.randomUUID();

  private Airline airlineWith(final AirlineStatus status) {
    final Airline airline = new Airline();
    airline.setStatus(status);
    when(this.airlineRepository.findById(this.airlineId)).thenReturn(Optional.of(airline));
    when(this.airlineRepository.save(airline)).thenReturn(airline);
    return airline;
  }

  private AuditEvent published() {
    final ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    verify(this.events).publishEvent(captor.capture());
    return (AuditEvent) captor.getValue();
  }

  @Test
  void approve_recordsEventWithOldAndNewStatus() {
    this.airlineWith(AirlineStatus.PENDING);

    this.service.changeStatusByAdmin(this.airlineId, AirlineStatus.ACTIVE, this.actorId);

    final AuditEvent event = published();
    assertThat(event.action()).isEqualTo("AIRLINE_APPROVED");
    assertThat(event.actorId()).isEqualTo(this.actorId);
    assertThat(event.actorRole()).isEqualTo(UserRole.ROLE_SYSTEM_ADMIN);
    assertThat(event.resourceType()).isEqualTo("AIRLINE");
    assertThat(event.resourceId()).isEqualTo(this.airlineId);
    assertThat(event.airlineId()).isEqualTo(this.airlineId);
    assertThat(event.detail()).containsEntry("from", "PENDING").containsEntry("to", "ACTIVE");
  }

  @Test
  void suspendAndBan_useTheirOwnActionNames() {
    this.airlineWith(AirlineStatus.ACTIVE);
    this.service.changeStatusByAdmin(this.airlineId, AirlineStatus.SUSPENDED, this.actorId);
    this.service.changeStatusByAdmin(this.airlineId, AirlineStatus.BANNED, this.actorId);

    final ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    verify(this.events, org.mockito.Mockito.times(2)).publishEvent(captor.capture());
    assertThat(captor.getAllValues()).extracting(e -> ((AuditEvent) e).action())
        .containsExactly("AIRLINE_SUSPENDED", "AIRLINE_BANNED");
  }

  @Test
  void unchangedStatusRecordsNothing() {
    this.airlineWith(AirlineStatus.ACTIVE);

    this.service.changeStatusByAdmin(this.airlineId, AirlineStatus.ACTIVE, this.actorId);

    verify(this.events, never()).publishEvent(any(Object.class));
  }

  @Test
  void unknownAirlineRecordsNothing() {
    when(this.airlineRepository.findById(this.airlineId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> this.service.changeStatusByAdmin(this.airlineId, AirlineStatus.BANNED, this.actorId))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.events, never()).publishEvent(any(Object.class));
  }
}
