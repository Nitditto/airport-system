package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
import com.nitditto.payload.response.FlightMealResponse;
import com.nitditto.payload.response.MealResponse;
import com.nitditto.payload.response.SeatInstanceResponse;
import com.nitditto.payload.response.SeatResponse;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.impl.TicketDetailsServiceImpl;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TicketDetailsServiceImplTest {

  private final TicketRepository ticketRepository = mock(TicketRepository.class);
  private final PricingClient pricingClient = mock(PricingClient.class);
  private final SeatClient seatClient = mock(SeatClient.class);
  private final AncillaryClient ancillaryClient = mock(AncillaryClient.class);
  private final TicketDetailsServiceImpl service = new TicketDetailsServiceImpl(this.ticketRepository,
      this.pricingClient, this.seatClient, this.ancillaryClient);

  private final UUID fareId = UUID.randomUUID();
  private final UUID seatA = UUID.randomUUID();
  private final UUID seatB = UUID.randomUUID();
  private final UUID mealId = UUID.randomUUID();

  private Booking booking() {
    final Booking booking = Booking.builder().fareId(this.fareId).seatInstanceIds(List.of(this.seatB, this.seatA))
        .mealIds(List.of(this.mealId)).ancillaryIds(List.of()).build();
    booking.setId(UUID.randomUUID());
    return booking;
  }

  @Test
  void buildsTicketsSeatsBaggageAndCharges() {
    final Booking booking = this.booking();
    final Passenger passenger = Passenger.builder().bookingId(booking.getId()).firstName("An").lastName("Nguyễn")
        .build();
    passenger.setId(UUID.randomUUID());
    when(this.ticketRepository.findByBookingIdIn(any())).thenReturn(List.of(Ticket.builder()
        .bookingId(booking.getId()).passengerId(passenger.getId()).ticketNumber("7380000000011")
        .seatInstanceId(this.seatA).build()));
    when(this.pricingClient.getFaresByIds(any())).thenReturn(ApiResponse.success(Map.of(this.fareId,
        FareResponse.builder().name("Phổ thông tiêu chuẩn").baggagePolicy(BaggagePolicyResponse.builder()
            .checkInBaggagePieces(1).checkInBaggageMaxWeight(23d).cabinBaggageMaxWeight(7d).build()).build())));
    when(this.seatClient.getSeatInstancesByIds(any())).thenReturn(ApiResponse.success(Map.of(
        this.seatA, SeatInstanceResponse.builder().premiumSuperCharge(60_000d)
            .seat(SeatResponse.builder().seatNumber("14A").build()).build(),
        this.seatB, SeatInstanceResponse.builder().premiumSuperCharge(0d)
            .seat(SeatResponse.builder().seatNumber("14B").build()).build())));
    when(this.ancillaryClient.getFlightMealsByIds(any())).thenReturn(ApiResponse.success(List.of(
        FlightMealResponse.builder().id(this.mealId).price(120_000d)
            .mealResponse(MealResponse.builder().name("Cơm gà").build()).build())));

    final TicketDetails details = this.service.load(List.of(booking), Map.of(booking.getId(), List.of(passenger)),
        Map.of()).get(booking.getId());

    assertThat(details.tickets()).containsExactly(new TicketLine("Nguyễn An", "7380000000011", "14A"));
    assertThat(details.seatNumbers()).containsExactly("14A", "14B");
    assertThat(details.fareName()).isEqualTo("Phổ thông tiêu chuẩn");
    assertThat(details.checkedBagPieces()).isEqualTo(1);
    assertThat(details.extras()).containsExactly("Cơm gà");
    assertThat(details.seatAmount()).isEqualTo(60_000d);
    assertThat(details.extrasAmount()).isEqualTo(120_000d);
  }

  @Test
  void listsEachPassengersOwnExtras() {
    final Booking booking = this.booking();
    booking.setMealIds(List.of());
    final Passenger an = Passenger.builder().bookingId(booking.getId()).firstName("An").lastName("Nguyễn").build();
    an.setId(UUID.randomUUID());
    final Passenger binh = Passenger.builder().bookingId(booking.getId()).firstName("Bình").lastName("Trần").build();
    binh.setId(UUID.randomUUID());
    when(this.ticketRepository.findByBookingIdIn(any())).thenReturn(List.of(
        Ticket.builder().bookingId(booking.getId()).passengerId(an.getId()).ticketNumber("7380000000011")
            .mealIds(List.of(this.mealId)).build(),
        Ticket.builder().bookingId(booking.getId()).passengerId(binh.getId()).ticketNumber("7380000000012")
            .mealIds(List.of(this.mealId)).build()));
    when(this.ancillaryClient.getFlightMealsByIds(any())).thenReturn(ApiResponse.success(List.of(
        FlightMealResponse.builder().id(this.mealId).price(120_000d)
            .mealResponse(MealResponse.builder().name("Cơm gà").build()).build())));

    final TicketDetails details = this.service.load(List.of(booking), Map.of(booking.getId(), List.of(an, binh)),
        Map.of()).get(booking.getId());

    assertThat(details.extras()).containsExactly("Nguyễn An: Cơm gà", "Trần Bình: Cơm gà");
    assertThat(details.extrasAmount()).isEqualTo(240_000d);
  }

  @Test
  void seatServiceDown_leavesSeatAmountUnknown_insteadOfZero() {
    final Booking booking = this.booking();
    when(this.seatClient.getSeatInstancesByIds(any())).thenThrow(new RuntimeException("down"));

    final TicketDetails details = this.service.load(List.of(booking), Map.of(), Map.of()).get(booking.getId());

    assertThat(details.seatNumbers()).isEmpty();
    assertThat(details.seatAmount()).isNull();
  }
}
