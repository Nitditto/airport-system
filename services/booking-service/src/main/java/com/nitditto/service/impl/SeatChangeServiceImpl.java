package com.nitditto.service.impl;

import com.nitditto.client.FlightClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.client.PricingClient;
import com.nitditto.client.SeatClient;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.FlightInstanceTimes;
import com.nitditto.model.Booking;
import com.nitditto.model.SeatChangeOrder;
import com.nitditto.model.Ticket;
import com.nitditto.payload.request.SeatChangeRequest;
import com.nitditto.payload.request.PaymentInitiateRequest;
import com.nitditto.payload.request.SeatHoldRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FareResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.payload.response.PaymentInitiateResponse;
import com.nitditto.payload.response.SeatChangeResponse;
import com.nitditto.payload.response.SeatHoldResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.SeatChangeOrderRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.BookingService;
import com.nitditto.service.SeatChangeService;
import com.nitditto.service.SeatReservationService;
import feign.FeignException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Slf4j
@Service
@RequiredArgsConstructor
// Có lời gọi HTTP (seat, pricing, flight-ops) nên không giữ transaction; save booking tự chạy transaction riêng.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class SeatChangeServiceImpl implements SeatChangeService {

  static final Duration CHANGE_CLOSES_BEFORE = Duration.ofHours(1);

  private final BookingRepository bookingRepository;
  private final SeatChangeOrderRepository orderRepository;
  private final PaymentClient paymentClient;
  private final TicketRepository ticketRepository;
  private final BookingService bookingService;
  private final SeatReservationService seatReservationService;
  private final SeatClient seatClient;
  private final PricingClient pricingClient;
  private final FlightClient flightClient;
  private final TransactionOperations transactionOperations;
  private final Clock clock;

  @Override
  public SeatChangeResponse changeSeat(final UUID bookingId, final UUID userId, final SeatChangeRequest request) {
    final Booking booking = this.bookingRepository.findById(bookingId)
        .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", bookingId));
    if (!userId.equals(booking.getUserId())) {
      throw new ForbiddenException("You can only change seats of your own booking");
    }
    final List<Ticket> tickets = this.ticketRepository.findByBookingId(bookingId);
    SeatChangeRules.requireChangeable(booking, tickets, request.fromSeatInstanceId(), request.toSeatInstanceId());
    if (!this.clock.instant().isBefore(this.departureOf(booking).minus(CHANGE_CLOSES_BEFORE))) {
      throw new BusinessException("Seats can be changed until 1 hour before departure");
    }
    final double difference = this.surchargeOf(request.toSeatInstanceId()) - this.surchargeOf(request.fromSeatInstanceId());
    if (difference > 0) {
      return this.startPaidChange(booking, userId, request, difference);
    }

    final List<UUID> newSeat = List.of(request.toSeatInstanceId());
    this.holdNewSeat(userId, booking, newSeat);
    this.seatReservationService.confirmBooked(userId, newSeat);
    final List<Ticket> changed = SeatChangeRules.swap(booking, tickets, request.fromSeatInstanceId(),
        request.toSeatInstanceId());
    try {
      // Booking và vé đổi cùng lúc: lệch nhau thì vé hiện ghế đã trả lại cho người khác mua.
      this.transactionOperations.executeWithoutResult(status -> {
        this.bookingRepository.save(booking);
        this.ticketRepository.saveAll(changed);
      });
    } catch (final RuntimeException ex) {
      this.seatReservationService.freeQuietly(newSeat);
      throw ex;
    }
    // Ghế cũ trả lại sau khi booking đã trỏ sang ghế mới: lỗi ở đây chỉ để ghế cũ kẹt BOOKED, không bán trùng.
    this.seatReservationService.freeQuietly(List.of(request.fromSeatInstanceId()));
    log.info("Seat changed bookingId={} from={} to={}", bookingId, request.fromSeatInstanceId(),
        request.toSeatInstanceId());
    return new SeatChangeResponse(this.bookingService.getBookingForVerifiedGuest(bookingId), null, null, null);
  }

  private SeatChangeResponse startPaidChange(final Booking booking, final UUID userId, final SeatChangeRequest request,
      final double amount) {
    if (request.paymentGateway() == null) {
      throw new BusinessException("Choose a payment gateway to pay for the more expensive seat");
    }
    final List<UUID> newSeat = List.of(request.toSeatInstanceId());
    final SeatHoldResponse hold = this.holdNewSeat(userId, booking, newSeat);
    final SeatChangeOrder order;
    try {
      order = this.orderRepository.save(SeatChangeOrder.builder().bookingId(booking.getId()).userId(userId)
          .fromSeatInstanceId(request.fromSeatInstanceId()).toSeatInstanceId(request.toSeatInstanceId())
          .amount(amount).status(SeatChangeOrder.Status.PENDING)
          .expiresAt(hold == null ? null : hold.getExpiresAt()).build());
    } catch (final RuntimeException ex) {
      this.seatReservationService.releaseQuietly(userId, newSeat);
      throw ex;
    }
    final PaymentInitiateResponse payment;
    try {
      // Link hết hạn cùng lúc ghế mới hết giữ chỗ: không trả tiền được cho ghế đã nhả.
      payment = this.paymentClient.initiatePayment(PaymentInitiateRequest.builder().userId(userId)
          .bookingId(order.getId()).amount(amount).paymentGateway(request.paymentGateway())
          .description("Seat change for booking " + booking.getBookingReference())
          .expiresAt(order.getExpiresAt()).build()).getBody().getData();
    } catch (final RuntimeException ex) {
      log.error("Payment initiation failed for seat change order {}", order.getId(), ex);
      order.setStatus(SeatChangeOrder.Status.FAILED);
      this.orderRepository.save(order);
      this.seatReservationService.releaseQuietly(userId, newSeat);
      throw ex;
    }
    log.info("Seat change awaiting payment orderId={} bookingId={} amount={}", order.getId(), booking.getId(), amount);
    return new SeatChangeResponse(null, order.getId(), amount, payment.getCheckoutUrl());
  }

  private double surchargeOf(final UUID seatInstanceId) {
    final Double price = this.seatClient.calculateSeatPrice(List.of(seatInstanceId));
    return price == null ? 0 : price;
  }

  // Giữ ghế mới trong đúng chuyến và hạng của fare, như lúc đặt (seat-service từ chối ghế khác chuyến/hạng).
  private SeatHoldResponse holdNewSeat(final UUID userId, final Booking booking, final List<UUID> newSeat) {
    final FareResponse fare = this.pricingClient.getFareById(booking.getFareId()).getData();
    try {
      return this.seatClient.hold(userId, SeatHoldRequest.builder().seatInstanceIds(newSeat)
          .flightInstanceId(booking.getFlightInstanceId()).cabinClassId(fare.getCabinClassId()).build()).getData();
    } catch (final FeignException.BadRequest ex) {
      throw new BusinessException("The new seat is not available or is not in your cabin");
    }
  }

  private Instant departureOf(final Booking booking) {
    final ResponseEntity<ApiResponse<FlightInstanceResponse>> response =
        this.flightClient.getFlightInstance(booking.getFlightInstanceId());
    final Instant departure = FlightInstanceTimes.departureInstant(
        response.getBody() == null ? null : response.getBody().getData());
    if (departure == null) {
      throw new BusinessException("Flight departure time is unknown");
    }
    return departure;
  }
}
