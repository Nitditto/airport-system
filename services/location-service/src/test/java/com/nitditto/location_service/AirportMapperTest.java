package com.nitditto.location_service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nitditto.mapper.AirportMapper;
import com.nitditto.model.Airport;
import com.nitditto.payload.request.AirportRequest;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AirportMapperTest {

  private static final ZoneId HCM = ZoneId.of("Asia/Ho_Chi_Minh");

  @Test
  void timeZone_isStoredAndReturned_soFlightOpsCanUseTheAirportClock() {
    final Airport airport = AirportMapper.toEntity(
        AirportRequest.builder().iataCode("HAN").name("Noi Bai").cityId(UUID.randomUUID()).timeZone(HCM).build());

    assertEquals("Asia/Ho_Chi_Minh", airport.getTimeZone());
    assertTrue(airport.isActive());
    assertEquals(HCM, AirportMapper.toResponse(airport, null).getTimeZone());
  }

  @Test
  void update_changesActiveAndTimeZone_onlyWhenGiven() {
    final Airport airport = AirportMapper.toEntity(
        AirportRequest.builder().iataCode("HAN").name("Noi Bai").cityId(UUID.randomUUID()).timeZone(HCM).build());

    AirportMapper.updateEntity(AirportRequest.builder().active(false).build(), airport);
    assertFalse(airport.isActive());
    assertEquals("Asia/Ho_Chi_Minh", airport.getTimeZone());

    AirportMapper.updateEntity(AirportRequest.builder().active(true).timeZone(ZoneId.of("Asia/Bangkok")).build(),
        airport);
    assertTrue(airport.isActive());
    assertEquals("Asia/Bangkok", airport.getTimeZone());
  }
}
