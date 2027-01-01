package com.nitditto.flight_ops_service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nitditto.exception.BusinessException;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.service.AircraftInService;
import org.junit.jupiter.api.Test;

class AircraftInServiceTest {

  @Test
  void aircraftWithoutSeatsCannotTakeFlights() {
    assertThatThrownBy(() -> AircraftInService.require(AircraftResponse.builder().code("VN-T1").totalSeats(0).build()))
        .isInstanceOf(BusinessException.class).hasMessageContaining("no seats");
  }
}
