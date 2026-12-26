package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.TicketStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Booking;
import com.nitditto.model.SeatChangeOrder;
import com.nitditto.model.Ticket;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.SeatChangeOrderRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.SeatReservationService;
import com.nitditto.service.impl.SeatChangeSettlementServiceImpl;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
class SeatChangeSettlementServiceImplTest {

  @Mock
  private SeatChangeOrderRepository orderRepository;
  @Mock
  private BookingRepository bookingRepository;
  @Mock
  private TicketRepository ticketRepository;
  @Mock
  private SeatReservationService seatReservationService;
  @Mock
  private BookingRefundService bookingRefundService;
  @InjectMocks
  private SeatChangeSettlementServiceImpl service;

  private final UUID oldSeat = UUID.randomUUID();
  private final UUID newSeat = UUID.randomUUID();
  private Booking booking;
  private SeatChangeOrder order;

  @BeforeEach
  void setUp() {
    TransactionSynchronizationManager.initSynchronization();
    this.booking = new Booking();
    this.booking.setId(UUID.randomUUID());
    this.booking.setBookingStatus(BookingStatus.CONFIRMED);
    this.booking.setSeatInstanceIds(List.of(this.oldSeat));
    this.order = SeatChangeOrder.builder().bookingId(this.booking.getId()).userId(UUID.randomUUID())
        .fromSeatInstanceId(this.oldSeat).toSeatInstanceId(this.newSeat).amount(240_000.0)
        .status(SeatChangeOrder.Status.PENDING).build();
    this.order.setId(UUID.randomUUID());
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  private void pendingOrderForConfirmedBooking() {
    when(this.orderRepository.findByIdForUpdate(this.order.getId())).thenReturn(Optional.of(this.order));
    when(this.bookingRepository.findByIdForUpdate(this.booking.getId())).thenReturn(Optional.of(this.booking));
    when(this.ticketRepository.findByBookingId(this.booking.getId()))
        .thenReturn(List.of(Ticket.builder().ticketStatus(TicketStatus.BOOKED).build()));
  }

  @Test
  void aPaymentForABooking_isNotASeatChange() {
    final UUID bookingId = UUID.randomUUID();
    when(this.orderRepository.findByIdForUpdate(bookingId)).thenReturn(Optional.empty());

    assertThat(this.service.settleIfSeatChange(bookingId)).isEmpty();
  }

  @Test
  void paidChange_swapsTheSeat_andFreesTheOldSeatAfterCommit() {
    pendingOrderForConfirmedBooking();

    assertThat(this.service.settleIfSeatChange(this.order.getId())).contains(this.booking.getId());

    verify(this.seatReservationService).confirmBooked(this.order.getUserId(), List.of(this.newSeat));
    assertThat(this.booking.getSeatInstanceIds()).containsExactly(this.newSeat);
    assertThat(this.order.getStatus()).isEqualTo(SeatChangeOrder.Status.COMPLETED);
    verify(this.seatReservationService, never()).freeQuietly(any());
    TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    verify(this.seatReservationService).freeQuietly(List.of(this.oldSeat));
  }

  @Test
  void seatLostWhilePaying_refundsTheDifference_andKeepsTheOldSeat() {
    pendingOrderForConfirmedBooking();
    doThrow(new BusinessException("Seats can no longer be confirmed for this booking"))
        .when(this.seatReservationService).confirmBooked(any(), any());

    this.service.settleIfSeatChange(this.order.getId());

    assertThat(this.order.getStatus()).isEqualTo(SeatChangeOrder.Status.FAILED);
    assertThat(this.booking.getSeatInstanceIds()).containsExactly(this.oldSeat);
    verify(this.bookingRefundService).refundUnfulfillablePayment(any(UUID.class), anyString());
  }

  @Test
  void alreadySettledOrder_isNotAppliedTwice() {
    this.order.setStatus(SeatChangeOrder.Status.COMPLETED);
    when(this.orderRepository.findByIdForUpdate(this.order.getId())).thenReturn(Optional.of(this.order));

    assertThat(this.service.settleIfSeatChange(this.order.getId())).contains(this.booking.getId());
    verify(this.seatReservationService, never()).confirmBooked(any(), any());
  }
}
