package com.nitditto.service.impl;

import com.nitditto.config.EvictLocationCaches;
import com.nitditto.event.LocationAudit;
import com.nitditto.model.Airport;
import com.nitditto.model.City;
import com.nitditto.payload.response.ImportResult;
import com.nitditto.payload.response.ImportResult.RowError;
import com.nitditto.repository.AirportRepository;
import com.nitditto.repository.CityRepository;
import com.nitditto.service.MasterDataImportService;
import java.io.InputStream;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MasterDataImportServiceImpl implements MasterDataImportService {

  static final int MAX_ROWS = 5000;
  private static final int BATCH_SIZE = 200;
  private static final List<String> CITY_HEADER = List.of("citycode", "name", "countrycode", "countryname");
  private static final List<String> AIRPORT_HEADER = List.of("iatacode", "name", "citycode", "timezone");

  private final CityRepository cityRepository;
  private final AirportRepository airportRepository;
  private final LocationAudit audit;

  @Override
  @Transactional
  @EvictLocationCaches
  public ImportResult importCities(final UUID actorId, final InputStream csv) {
    final List<CsvReader.Row> rows = CsvReader.read(csv, CITY_HEADER, MAX_ROWS);
    final Set<String> existing = new HashSet<>();
    for (final List<String> chunk : chunks(codes(rows, 0))) {
      this.cityRepository.findByCityCodeIn(chunk).forEach(c -> existing.add(c.getCityCode().toUpperCase(Locale.ROOT)));
    }
    final List<RowError> errors = new ArrayList<>();
    final Set<String> seen = new HashSet<>();
    final List<City> cities = new ArrayList<>(rows.size());
    for (final CsvReader.Row row : rows) {
      final int before = errors.size();
      if (row.cells().size() != CITY_HEADER.size()) {
        errors.add(new RowError(row.line(), "Expected " + CITY_HEADER.size() + " columns"));
        continue;
      }
      final String code = row.cells().get(0).toUpperCase(Locale.ROOT);
      final String name = row.cells().get(1);
      final String countryCode = row.cells().get(2).toUpperCase(Locale.ROOT);
      final String countryName = row.cells().get(3);
      check(errors, row, !code.isEmpty() && code.length() <= 10, "cityCode is required, at most 10 characters");
      check(errors, row, !name.isEmpty() && name.length() <= 100, "name is required, at most 100 characters");
      check(errors, row, !countryCode.isEmpty() && countryCode.length() <= 5,
          "countryCode is required, at most 5 characters");
      check(errors, row, !countryName.isEmpty() && countryName.length() <= 100,
          "countryName is required, at most 100 characters");
      check(errors, row, !existing.contains(code), "City " + code + " already exists");
      check(errors, row, code.isEmpty() || seen.add(code), "City " + code + " appears more than once in the file");
      if (errors.size() == before) {
        cities.add(City.builder().cityCode(code).name(name).countryCode(countryCode).countryName(countryName).build());
      }
    }
    if (!errors.isEmpty()) {
      return new ImportResult(rows.size(), 0, errors);
    }
    chunks(cities).forEach(this.cityRepository::saveAll);
    this.audit.record(actorId, "CITIES_IMPORTED", "CITY", null, Map.of("created", String.valueOf(cities.size())));
    return new ImportResult(rows.size(), cities.size(), List.of());
  }

  @Override
  @Transactional
  @EvictLocationCaches
  public ImportResult importAirports(final UUID actorId, final InputStream csv) {
    final List<CsvReader.Row> rows = CsvReader.read(csv, AIRPORT_HEADER, MAX_ROWS);
    final Set<String> existing = new HashSet<>();
    for (final List<String> chunk : chunks(codes(rows, 0))) {
      this.airportRepository.findByIataCodeIn(chunk)
          .forEach(a -> existing.add(a.getIataCode().toUpperCase(Locale.ROOT)));
    }
    final Map<String, UUID> cityIdByCode = new HashMap<>();
    for (final List<String> chunk : chunks(codes(rows, 2))) {
      this.cityRepository.findByCityCodeIn(chunk)
          .forEach(c -> cityIdByCode.put(c.getCityCode().toUpperCase(Locale.ROOT), c.getId()));
    }
    final List<RowError> errors = new ArrayList<>();
    final Set<String> seen = new HashSet<>();
    final List<Airport> airports = new ArrayList<>(rows.size());
    for (final CsvReader.Row row : rows) {
      final int before = errors.size();
      if (row.cells().size() != AIRPORT_HEADER.size()) {
        errors.add(new RowError(row.line(), "Expected " + AIRPORT_HEADER.size() + " columns"));
        continue;
      }
      final String iata = row.cells().get(0).toUpperCase(Locale.ROOT);
      final String name = row.cells().get(1);
      final String cityCode = row.cells().get(2).toUpperCase(Locale.ROOT);
      final ZoneId zone = zoneOf(row.cells().get(3));
      check(errors, row, iata.matches("[A-Z]{3}"), "iataCode must be 3 letters");
      check(errors, row, !name.isEmpty() && name.length() <= 255, "name is required, at most 255 characters");
      check(errors, row, cityIdByCode.containsKey(cityCode), "City " + cityCode + " does not exist");
      check(errors, row, zone != null, "timeZone must be a zone id such as Asia/Ho_Chi_Minh");
      check(errors, row, !existing.contains(iata), "Airport " + iata + " already exists");
      check(errors, row, iata.isEmpty() || seen.add(iata), "Airport " + iata + " appears more than once in the file");
      if (errors.size() == before) {
        airports.add(Airport.builder().iataCode(iata).name(name).cityId(cityIdByCode.get(cityCode))
            .timeZone(zone.getId()).build());
      }
    }
    if (!errors.isEmpty()) {
      return new ImportResult(rows.size(), 0, errors);
    }
    chunks(airports).forEach(this.airportRepository::saveAll);
    this.audit.record(actorId, "AIRPORTS_IMPORTED", "AIRPORT", null,
        Map.of("created", String.valueOf(airports.size())));
    return new ImportResult(rows.size(), airports.size(), List.of());
  }

  private static void check(final List<RowError> errors, final CsvReader.Row row, final boolean ok,
      final String message) {
    if (!ok) {
      errors.add(new RowError(row.line(), message));
    }
  }

  // Mã ở cột column của mọi dòng, viết hoa, bỏ trống và trùng: để tra DB một lần theo lô.
  private static List<String> codes(final List<CsvReader.Row> rows, final int column) {
    return rows.stream().filter(r -> r.cells().size() > column)
        .map(r -> r.cells().get(column).toUpperCase(Locale.ROOT)).filter(c -> !c.isEmpty()).distinct().toList();
  }

  private static ZoneId zoneOf(final String id) {
    try {
      return id.isEmpty() ? null : ZoneId.of(id);
    } catch (final DateTimeException ex) {
      return null;
    }
  }

  private static <T> List<List<T>> chunks(final List<T> items) {
    final List<List<T>> result = new ArrayList<>();
    for (int i = 0; i < items.size(); i += BATCH_SIZE) {
      result.add(items.subList(i, Math.min(i + BATCH_SIZE, items.size())));
    }
    return result;
  }
}
