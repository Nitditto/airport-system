package com.nitditto.service.impl;

import com.nitditto.client.AirlineClient;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.payload.response.AirlineLoadFactorRow;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.repository.FlightInstanceRepository;
import com.nitditto.service.FlightLoadFactorService;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightLoadFactorServiceImpl implements FlightLoadFactorService {

  static final int MAX_DAYS = 92;
  private static final int BATCH_SIZE = 200;

  private final FlightInstanceRepository flightInstanceRepository;
  private final AirlineClient airlineClient;

  @Override
  public List<AirlineLoadFactorRow> byAirline(final LocalDate from, final LocalDate to) {
    checkRange(from, to);
    final List<FlightInstanceRepository.AirlineSeats> sums = this.flightInstanceRepository
        .sumSeatsByAirline(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    final Map<UUID, AirlineResponse> airlines = this.airlines(sums.stream().map(s -> s.getAirlineId()).toList());
    final List<AirlineLoadFactorRow> rows = new ArrayList<>(sums.size());
    for (final FlightInstanceRepository.AirlineSeats sum : sums) {
      final AirlineResponse airline = airlines.get(sum.getAirlineId());
      rows.add(new AirlineLoadFactorRow(sum.getAirlineId(), airline != null ? airline.getIataCode() : null,
          airline != null ? airline.getName() : null, sum.getFlights(), sum.getSeats(), sum.getSold()));
    }
    rows.sort(Comparator.comparingLong(AirlineLoadFactorRow::seats).reversed());
    return rows;
  }

  @Override
  public AirlineLoadFactorRow forOwner(final UUID ownerId, final LocalDate from, final LocalDate to) {
    checkRange(from, to);
    final AirlineResponse airline = this.airlineClient.getAirlineByOwner(ownerId).getData();
    if (airline == null) {
      throw new ForbiddenException("You do not own an airline");
    }
    final FlightInstanceRepository.AirlineSeats sum = this.flightInstanceRepository.sumSeatsOfAirline(airline.getId(),
        from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    return new AirlineLoadFactorRow(airline.getId(), airline.getIataCode(), airline.getName(),
        sum == null ? 0 : sum.getFlights(), sum == null ? 0 : sum.getSeats(), sum == null ? 0 : sum.getSold());
  }

  private static void checkRange(final LocalDate from, final LocalDate to) {
    if (from == null || to == null || to.isBefore(from)) {
      throw new BusinessException("from and to are required and to must not be before from");
    }
    if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
      throw new BusinessException("The report covers at most " + MAX_DAYS + " days");
    }
  }

  // Thiếu tên hãng thì số ghế vẫn đúng, chỉ hiện id: không làm hỏng cả báo cáo vì airline-core lỗi.
  private Map<UUID, AirlineResponse> airlines(final List<UUID> ids) {
    final Map<UUID, AirlineResponse> airlines = new HashMap<>();
    try {
      for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
        airlines.putAll(Objects.requireNonNullElse(this.airlineClient
            .getAirlinesByIds(ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()))).getData(), Map.of()));
      }
    } catch (final RuntimeException ex) {
      return Map.of();
    }
    return airlines;
  }
}
