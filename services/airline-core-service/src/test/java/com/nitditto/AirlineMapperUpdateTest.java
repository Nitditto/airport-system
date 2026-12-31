package com.nitditto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.nitditto.mapper.AirlineMapper;
import com.nitditto.model.Airline;
import com.nitditto.payload.request.AirlineRequest;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AirlineMapperUpdateTest {

  private final UUID city = UUID.randomUUID();
  private final Airline airline = Airline.builder().headquartersCityId(this.city).build();

  @Test
  void updateWithoutCityKeepsHeadquarters() {
    AirlineMapper.updateEntity(this.airline, new AirlineRequest());

    assertEquals(this.city, this.airline.getHeadquartersCityId());
  }

  @Test
  void updateWithCityReplacesHeadquarters() {
    final UUID other = UUID.randomUUID();
    final AirlineRequest request = new AirlineRequest();
    request.setHeadquartersCityId(other);

    AirlineMapper.updateEntity(this.airline, request);

    assertEquals(other, this.airline.getHeadquartersCityId());
  }
}
