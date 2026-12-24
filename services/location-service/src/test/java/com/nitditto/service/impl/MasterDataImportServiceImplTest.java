package com.nitditto.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.event.LocationAudit;
import com.nitditto.model.Airport;
import com.nitditto.model.City;
import com.nitditto.payload.response.ImportResult;
import com.nitditto.repository.AirportRepository;
import com.nitditto.repository.CityRepository;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MasterDataImportServiceImplTest {

  private static final UUID ACTOR = UUID.randomUUID();

  private CityRepository cityRepository;
  private AirportRepository airportRepository;
  private MasterDataImportServiceImpl service;
  private LocationAudit audit;

  @BeforeEach
  void setUp() {
    this.cityRepository = mock(CityRepository.class);
    this.airportRepository = mock(AirportRepository.class);
    this.audit = mock(LocationAudit.class);
    this.service = new MasterDataImportServiceImpl(this.cityRepository, this.airportRepository, this.audit);
  }

  private static InputStream csv(final String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  private static City city(final String code) {
    final City city = City.builder().cityCode(code).name(code).countryCode("VN").countryName("Việt Nam").build();
    city.setId(UUID.randomUUID());
    return city;
  }

  @Test
  void importCities_savesAllRowsInBatchesOf200_whenEveryRowIsValid() {
    final StringBuilder text = new StringBuilder("cityCode,name,countryCode,countryName\n");
    for (int i = 0; i < 450; i++) {
      text.append("C").append(i).append(",City ").append(i).append(",vn,Việt Nam\n");
    }
    when(this.cityRepository.findByCityCodeIn(anyCollection())).thenReturn(List.of());

    final ImportResult result = this.service.importCities(ACTOR, csv(text.toString()));

    assertEquals(450, result.created());
    verify(this.audit).record(eq(ACTOR), eq("CITIES_IMPORTED"), eq("CITY"), isNull(),
        eq(java.util.Map.of("created", "450")));
    assertTrue(result.errors().isEmpty());
    verify(this.cityRepository, times(3)).findByCityCodeIn(anyCollection());
    @SuppressWarnings("unchecked")
    final ArgumentCaptor<List<City>> saved = ArgumentCaptor.forClass(List.class);
    verify(this.cityRepository, times(3)).saveAll(saved.capture());
    assertEquals(List.of(200, 200, 50), saved.getAllValues().stream().map(List::size).toList());
    assertEquals("VN", saved.getAllValues().get(0).get(0).getCountryCode());
  }

  @Test
  void importCities_reportsEveryBadLine_andWritesNothing() {
    when(this.cityRepository.findByCityCodeIn(anyCollection())).thenReturn(List.of(city("HAN")));

    final ImportResult result = this.service.importCities(ACTOR, csv("""
        cityCode,name,countryCode,countryName
        han,Hà Nội,VN,Việt Nam
        DAD,Đà Nẵng,VN,Việt Nam
        dad,Đà Nẵng 2,VN,Việt Nam
        HUI,,VN,Việt Nam
        PQC,Phú Quốc,VN
        """));

    assertEquals(0, result.created());
    assertEquals(List.of(2, 4, 5, 6), result.errors().stream().map(ImportResult.RowError::line).toList());
    verify(this.cityRepository, never()).saveAll(any());
    verify(this.audit, never()).record(any(), anyString(), anyString(), any(), anyMap());
  }

  @Test
  void importAirports_resolvesCityByCode_andChecksZoneAndDuplicates() {
    final City hanoi = city("HAN");
    when(this.cityRepository.findByCityCodeIn(anyCollection())).thenReturn(List.of(hanoi));
    when(this.airportRepository.findByIataCodeIn(anyCollection())).thenReturn(List.of());

    final ImportResult ok = this.service.importAirports(ACTOR, csv("""
        iataCode,name,cityCode,timeZone
        han,"Nội Bài, Hà Nội",han,Asia/Ho_Chi_Minh
        """));

    assertEquals(1, ok.created());
    @SuppressWarnings("unchecked")
    final ArgumentCaptor<List<Airport>> saved = ArgumentCaptor.forClass(List.class);
    verify(this.airportRepository).saveAll(saved.capture());
    final Airport airport = saved.getValue().get(0);
    assertEquals("HAN", airport.getIataCode());
    assertEquals(hanoi.getId(), airport.getCityId());
    assertEquals("Asia/Ho_Chi_Minh", airport.getTimeZone());
    assertTrue(airport.isActive());

    final ImportResult bad = this.service.importAirports(ACTOR, csv("""
        iataCode,name,cityCode,timeZone
        VII,Vinh,VII,Asia/Ho_Chi_Minh
        HPH,Cát Bi,HAN,Mars/Base
        HN,Nội Bài,HAN,Asia/Ho_Chi_Minh
        """));

    assertEquals(0, bad.created());
    assertEquals(List.of(2, 3, 4), bad.errors().stream().map(ImportResult.RowError::line).toList());
    verify(this.airportRepository, times(1)).saveAll(any());
  }
}
