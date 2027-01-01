package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.AircraftStatus;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Aircraft;
import com.nitditto.model.Airline;
import com.nitditto.payload.request.AircraftRequest;
import com.nitditto.repository.AircraftRepository;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.impl.AircraftServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AircraftSeatRuleTest {

  @Mock
  private AircraftRepository aircraftRepository;
  @Mock
  private AirlineRepository airlineRepository;
  @InjectMocks
  private AircraftServiceImpl service;

  private final UUID ownerId = UUID.randomUUID();
  private final Airline airline = activeAirline();

  private static Airline activeAirline() {
    final Airline airline = new Airline();
    airline.setId(UUID.randomUUID());
    airline.setStatus(AirlineStatus.ACTIVE);
    return airline;
  }

  private AircraftRequest request(final Integer economy) {
    final AircraftRequest request = new AircraftRequest();
    request.setCode("VN-T1");
    request.setModel("A320");
    request.setManufacturer("Airbus");
    request.setSeatingCapacity(180);
    request.setEconomySeats(economy);
    request.setStatus(AircraftStatus.ACTIVE);
    request.setIsAvailable(true);
    return request;
  }

  private void existing(final UUID id) {
    final Aircraft aircraft = new Aircraft();
    aircraft.setId(id);
    aircraft.setAirlineId(this.airline.getId());
    aircraft.setCode("VN-T1");
    aircraft.setSeatingCapacity(180);
    when(this.aircraftRepository.findByIdAndAirlineId(id, this.airline.getId())).thenReturn(aircraft);
  }

  @Test
  void createWithoutAnyCabinSeatsIsRejected() {
    when(this.airlineRepository.findByOwnerId(this.ownerId)).thenReturn(Optional.of(this.airline));

    assertThatThrownBy(() -> this.service.createAircraft(this.request(null), this.ownerId))
        .isInstanceOf(BusinessException.class).hasMessageContaining("at least one cabin class");
    verify(this.aircraftRepository, never()).save(any());
  }

  @Test
  void updateThatRemovesEveryCabinSeatIsRejected() {
    final UUID id = UUID.randomUUID();
    when(this.airlineRepository.findByOwnerId(this.ownerId)).thenReturn(Optional.of(this.airline));
    this.existing(id);

    assertThatThrownBy(() -> this.service.updateAircraft(id, this.request(null), this.ownerId))
        .isInstanceOf(BusinessException.class).hasMessageContaining("at least one cabin class");
    verify(this.aircraftRepository, never()).save(any());
  }

  @Test
  void updateWithMoreSeatsThanCapacityIsRejected() {
    final UUID id = UUID.randomUUID();
    when(this.airlineRepository.findByOwnerId(this.ownerId)).thenReturn(Optional.of(this.airline));
    this.existing(id);

    assertThatThrownBy(() -> this.service.updateAircraft(id, this.request(181), this.ownerId))
        .isInstanceOf(BusinessException.class);
    verify(this.aircraftRepository, never()).save(any());
  }

  @Test
  void createWithSeatsWithinCapacityIsSaved() {
    when(this.airlineRepository.findByOwnerId(this.ownerId)).thenReturn(Optional.of(this.airline));
    when(this.aircraftRepository.save(any())).thenAnswer(call -> call.getArgument(0));

    assertThat(this.service.createAircraft(this.request(180), this.ownerId).getTotalSeats()).isEqualTo(180);
  }
}
