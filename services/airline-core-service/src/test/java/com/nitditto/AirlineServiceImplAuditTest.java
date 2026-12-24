package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.UserRole;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Airline;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.repository.AircraftRepository;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.AdminAirlineAction;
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
    lenient().when(this.airlineRepository.save(airline)).thenReturn(airline);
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

    this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.APPROVE, null, this.actorId);

    final AuditEvent event = published();
    assertThat(event.action()).isEqualTo("AIRLINE_APPROVED");
    assertThat(event.actorId()).isEqualTo(this.actorId);
    assertThat(event.actorRole()).isEqualTo(UserRole.ROLE_SYSTEM_ADMIN);
    assertThat(event.resourceType()).isEqualTo("AIRLINE");
    assertThat(event.resourceId()).isEqualTo(this.airlineId);
    assertThat(event.airlineId()).isEqualTo(this.airlineId);
    assertThat(event.detail()).containsEntry("from", "PENDING").containsEntry("to", "ACTIVE")
        .doesNotContainKey("reason");
  }

  @Test
  void suspend_storesReasonInAuditAndMovesStatus() {
    final Airline airline = this.airlineWith(AirlineStatus.ACTIVE);

    this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.SUSPEND, "  Thiếu giấy phép  ", this.actorId);

    assertThat(airline.getStatus()).isEqualTo(AirlineStatus.SUSPENDED);
    final AuditEvent event = published();
    assertThat(event.action()).isEqualTo("AIRLINE_SUSPENDED");
    assertThat(event.detail()).containsEntry("reason", "Thiếu giấy phép").containsEntry("to", "SUSPENDED");
  }

  @Test
  void ban_andReactivate_useTheirOwnActionNames() {
    final Airline airline = this.airlineWith(AirlineStatus.SUSPENDED);
    this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.BAN, "Gian lận", this.actorId);
    this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.REACTIVATE, null, this.actorId);

    assertThat(airline.getStatus()).isEqualTo(AirlineStatus.ACTIVE);
    final ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    verify(this.events, org.mockito.Mockito.times(2)).publishEvent(captor.capture());
    assertThat(captor.getAllValues()).extracting(e -> ((AuditEvent) e).action())
        .containsExactly("AIRLINE_BANNED", "AIRLINE_REACTIVATED");
  }

  @Test
  void suspendAndBanRequireReason_andChangeNothingWithout() {
    for (final AdminAirlineAction action : new AdminAirlineAction[] {AdminAirlineAction.SUSPEND, AdminAirlineAction.BAN}) {
      for (final String reason : new String[] {null, "", "   "}) {
        assertThatThrownBy(() -> this.service.changeStatusByAdmin(this.airlineId, action, reason, this.actorId))
            .isInstanceOf(BusinessException.class).hasMessageContaining("Reason");
      }
    }
    verify(this.airlineRepository, never()).save(any(Airline.class));
    verify(this.events, never()).publishEvent(any(Object.class));
  }

  @Test
  void transitionsOutsideTheLifecycleAreRejected() {
    final Airline airline = this.airlineWith(AirlineStatus.ACTIVE);

    assertThatThrownBy(() -> this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.APPROVE, null, this.actorId))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.REACTIVATE, null, this.actorId))
        .isInstanceOf(BusinessException.class);
    airline.setStatus(AirlineStatus.BANNED);
    assertThatThrownBy(() -> this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.SUSPEND, "x", this.actorId))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.BAN, "x", this.actorId))
        .isInstanceOf(BusinessException.class);
    verify(this.events, never()).publishEvent(any(Object.class));
  }

  @Test
  void unknownAirlineRecordsNothing() {
    when(this.airlineRepository.findById(this.airlineId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> this.service.changeStatusByAdmin(this.airlineId, AdminAirlineAction.BAN, "x", this.actorId))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.events, never()).publishEvent(any(Object.class));
  }
}
