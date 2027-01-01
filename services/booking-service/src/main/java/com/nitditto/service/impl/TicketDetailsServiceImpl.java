package com.nitditto.service.impl;

import com.nitditto.client.AncillaryClient;
import com.nitditto.client.PricingClient;
import com.nitditto.client.SeatClient;
import com.nitditto.model.Booking;
import com.nitditto.model.Passenger;
import com.nitditto.model.Ticket;
import com.nitditto.payload.event.BookingReservationEvent.TicketDetails;
import com.nitditto.payload.event.BookingReservationEvent.TicketLine;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.BaggagePolicyResponse;
import com.nitditto.payload.response.FareResponse;
import com.nitditto.payload.response.FlightCabinAncillaryResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.payload.response.FlightMealResponse;
import com.nitditto.payload.response.SeatInstanceResponse;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.TicketDetailsService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class TicketDetailsServiceImpl implements TicketDetailsService {

  private final TicketRepository ticketRepository;
  private final PricingClient pricingClient;
  private final SeatClient seatClient;
  private final AncillaryClient ancillaryClient;

  @Override
  public Map<UUID, TicketDetails> load(final List<Booking> bookings,
      final Map<UUID, List<Passenger>> passengersByBookingId, final Map<UUID, FlightInstanceResponse> flights) {
    if (bookings.isEmpty()) {
      return Map.of();
    }
    final Map<UUID, List<Ticket>> tickets = this.ticketRepository
        .findByBookingIdIn(bookings.stream().map(Booking::getId).toList()).stream()
        .collect(Collectors.groupingBy(Ticket::getBookingId));
    final Map<UUID, FareResponse> fares = fetch("fares", ids(bookings, b -> Stream.ofNullable(b.getFareId())),
        chunk -> this.pricingClient.getFaresByIds(chunk).getData());
    final Map<UUID, SeatInstanceResponse> seats = fetch("seats", ids(bookings, b -> orEmpty(b.getSeatInstanceIds())),
        chunk -> this.seatClient.getSeatInstancesByIds(chunk).getData());
    final Map<UUID, FlightMealResponse> meals = fetch("meals",
        ids(bookings, b -> chosen(b, tickets, Ticket::getMealIds, b.getMealIds())),
        chunk -> byId(this.ancillaryClient.getFlightMealsByIds(chunk), FlightMealResponse::getId));
    final Map<UUID, FlightCabinAncillaryResponse> ancillaries = fetch("ancillaries",
        ids(bookings, b -> chosen(b, tickets, Ticket::getAncillaryIds, b.getAncillaryIds())),
        chunk -> byId(this.ancillaryClient.getFlightCabinAncillariesByIds(chunk), FlightCabinAncillaryResponse::getId));

    final Map<UUID, TicketDetails> result = new HashMap<>();
    for (final Booking booking : bookings) {
      final FlightInstanceResponse flight = get(flights, booking.getFlightInstanceId());
      final FareResponse fare = get(fares, booking.getFareId());
      final BaggagePolicyResponse baggage = fare != null ? fare.getBaggagePolicy() : null;
      final List<SeatInstanceResponse> bookingSeats = orEmpty(booking.getSeatInstanceIds()).map(id -> get(seats, id))
          .filter(Objects::nonNull).toList();
      final List<Choice> choices = choices(booking, tickets.getOrDefault(booking.getId(), List.of()),
          passengersByBookingId.getOrDefault(booking.getId(), List.of()));
      final List<String> extras = new ArrayList<>();
      double extrasAmount = 0;
      for (final Choice choice : choices) {
        final FlightMealResponse meal = choice.meal() ? get(meals, choice.id()) : null;
        final FlightCabinAncillaryResponse item = choice.meal() ? null : get(ancillaries, choice.id());
        if (meal == null && item == null) {
          continue;
        }
        final String name = meal != null
            ? (meal.getMealResponse() != null ? meal.getMealResponse().getName() : "Suất ăn")
            : (item.getAncillaryResponse() != null ? item.getAncillaryResponse().getName() : "Dịch vụ");
        extras.add(choice.passenger() == null ? name : choice.passenger() + ": " + name);
        extrasAmount += Objects.requireNonNullElse(meal != null ? meal.getPrice() : item.getPrice(), 0.0);
      }
      // Thiếu dữ liệu ghế/dịch vụ (service lỗi) thì để null, email bỏ dòng chi tiết giá thay vì cộng sai.
      final boolean seatsKnown = bookingSeats.size() == orEmpty(booking.getSeatInstanceIds()).count();
      final boolean extrasKnown = extras.size() == choices.size();
      result.put(booking.getId(), new TicketDetails(
          flight != null ? flight.getArrivalDateTime() : null,
          flight != null ? flight.getFormatedDuration() : null,
          flight != null ? flight.getAirlineName() : null,
          fare != null ? fare.getName() : null,
          booking.getCabinClassType(),
          ticketLines(tickets.getOrDefault(booking.getId(), List.of()),
              passengersByBookingId.getOrDefault(booking.getId(), List.of()), seats),
          bookingSeats.stream().map(s -> s.getSeat() != null ? s.getSeat().getSeatNumber() : null)
              .filter(Objects::nonNull).sorted().toList(),
          baggage != null ? baggage.getCheckInBaggagePieces() : null,
          baggage != null ? baggage.getCheckInBaggageMaxWeight() : null,
          baggage != null ? baggage.getCabinBaggageMaxWeight() : null,
          extras,
          seatsKnown ? bookingSeats.stream().mapToDouble(s -> Objects.requireNonNullElse(s.getPremiumSuperCharge(), 0.0))
              .sum() : null,
          extrasKnown ? extrasAmount : null));
    }
    return result;
  }

  /** Một suất ăn hoặc dịch vụ đã chọn; passenger null với đơn cũ chỉ lưu danh sách chung. */
  private record Choice(UUID id, boolean meal, String passenger) {
  }

  private static List<Choice> choices(final Booking booking, final List<Ticket> tickets,
      final List<Passenger> passengers) {
    final Map<UUID, Passenger> byId = passengers.stream()
        .collect(Collectors.toMap(Passenger::getId, Function.identity(), (a, b) -> a));
    final List<Choice> perPassenger = tickets.stream()
        .sorted(Comparator.comparing(Ticket::getTicketNumber, Comparator.nullsLast(Comparator.naturalOrder())))
        .flatMap(t -> {
          final String name = fullName(byId.get(t.getPassengerId()));
          return Stream.concat(orEmpty(t.getMealIds()).map(id -> new Choice(id, true, name)),
              orEmpty(t.getAncillaryIds()).map(id -> new Choice(id, false, name)));
        })
        .toList();
    if (!perPassenger.isEmpty()) {
      return perPassenger;
    }
    return Stream.concat(orEmpty(booking.getMealIds()).map(id -> new Choice(id, true, null)),
        orEmpty(booking.getAncillaryIds()).map(id -> new Choice(id, false, null))).toList();
  }

  private static Stream<UUID> chosen(final Booking booking, final Map<UUID, List<Ticket>> tickets,
      final Function<Ticket, List<UUID>> ofTicket, final List<UUID> ofBooking) {
    return Stream.concat(orEmpty(ofBooking),
        tickets.getOrDefault(booking.getId(), List.of()).stream().flatMap(t -> orEmpty(ofTicket.apply(t))));
  }

  private static List<TicketLine> ticketLines(final List<Ticket> tickets, final List<Passenger> passengers,
      final Map<UUID, SeatInstanceResponse> seats) {
    final Map<UUID, Passenger> byId = passengers.stream()
        .collect(Collectors.toMap(Passenger::getId, Function.identity(), (a, b) -> a));
    return tickets.stream().sorted(Comparator.comparing(Ticket::getTicketNumber,
            Comparator.nullsLast(Comparator.naturalOrder())))
        .map(t -> new TicketLine(fullName(byId.get(t.getPassengerId())), t.getTicketNumber(),
            seatNumber(get(seats, t.getSeatInstanceId()))))
        .toList();
  }

  private static String seatNumber(final SeatInstanceResponse seat) {
    return seat != null && seat.getSeat() != null ? seat.getSeat().getSeatNumber() : null;
  }

  // Họ trước tên như vé và UI ("Nguyễn An").
  public static String fullName(final Passenger passenger) {
    if (passenger == null) {
      return null;
    }
    return Stream.of(passenger.getLastName(), passenger.getFirstName())
        .filter(part -> part != null && !part.isBlank())
        .collect(Collectors.joining(" "));
  }

  // Map.of() (khi service lỗi) ném NPE với key null; id null trong booking cũ thì coi như không có dữ liệu.
  private static <T> T get(final Map<UUID, T> map, final UUID id) {
    return id == null ? null : map.get(id);
  }

  private static <T> Map<UUID, T> byId(final ApiResponse<List<T>> response, final Function<T, UUID> id) {
    if (response == null || response.getData() == null) {
      return Map.of();
    }
    return response.getData().stream().collect(Collectors.toMap(id, Function.identity(), (a, b) -> a));
  }

  // Chia lô khớp @Size(max = 200) của các endpoint batch-by-ids; lỗi thì trả rỗng (email vẫn gửi, thiếu phần đó).
  private static <T> Map<UUID, T> fetch(final String what, final List<UUID> ids,
      final Function<List<UUID>, Map<UUID, T>> call) {
    final Map<UUID, T> result = new HashMap<>();
    try {
      for (int from = 0; from < ids.size(); from += BookingEnrichmentServiceImpl.BATCH_SIZE) {
        final Map<UUID, T> part = call.apply(
            ids.subList(from, Math.min(from + BookingEnrichmentServiceImpl.BATCH_SIZE, ids.size())));
        if (part != null) {
          result.putAll(part);
        }
      }
      return result;
    } catch (final RuntimeException ex) {
      log.warn("Could not load {} for ticket email: {}", what, ex.getMessage());
      return Map.of();
    }
  }

  private static List<UUID> ids(final List<Booking> bookings, final Function<Booking, Stream<UUID>> ids) {
    return bookings.stream().flatMap(ids).filter(Objects::nonNull).distinct().toList();
  }

  private static <T> Stream<T> orEmpty(final List<T> list) {
    return list != null ? list.stream() : Stream.empty();
  }
}
