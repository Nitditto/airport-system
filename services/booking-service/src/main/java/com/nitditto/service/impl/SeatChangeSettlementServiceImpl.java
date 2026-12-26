package com.nitditto.service.impl;

import com.nitditto.exception.BusinessException;
import com.nitditto.model.Booking;
import com.nitditto.model.SeatChangeOrder;
import com.nitditto.model.Ticket;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.SeatChangeOrderRepository;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.SeatChangeSettlementService;
import com.nitditto.service.SeatReservationService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Service
@RequiredArgsConstructor
public class SeatChangeSettlementServiceImpl implements SeatChangeSettlementService {

  private final SeatChangeOrderRepository orderRepository;
  private final BookingRepository bookingRepository;
  private final TicketRepository ticketRepository;
  private final SeatReservationService seatReservationService;
  private final BookingRefundService bookingRefundService;

  // Lỗi gọi seat/payment-service nổi lên và rollback (đơn vẫn PENDING): Kafka retry; xác nhận ghế và hoàn tiền idempotent.
  @Override
  @Transactional
  public Optional<UUID> settleIfSeatChange(final UUID paymentTargetId) {
    final Optional<SeatChangeOrder> found = this.orderRepository.findByIdForUpdate(paymentTargetId);
    if (found.isEmpty()) {
      return Optional.empty();
    }
    final SeatChangeOrder order = found.get();
    if (order.getStatus() != SeatChangeOrder.Status.PENDING) {
      return Optional.of(order.getBookingId());
    }
    final Booking booking = this.bookingRepository.findByIdForUpdate(order.getBookingId()).orElse(null);
    List<Ticket> tickets = List.of();
    try {
      if (booking == null) {
        throw new BusinessException("The booking no longer exists");
      }
      tickets = this.ticketRepository.findByBookingId(booking.getId());
      SeatChangeRules.requireChangeable(booking, tickets, order.getFromSeatInstanceId(), order.getToSeatInstanceId());
      this.seatReservationService.confirmBooked(order.getUserId(), List.of(order.getToSeatInstanceId()));
    } catch (final BusinessException ex) {
      log.warn("Paid seat change {} cannot be applied ({}): refunding", order.getId(), ex.getMessage());
      order.setStatus(SeatChangeOrder.Status.FAILED);
      this.orderRepository.save(order);
      this.bookingRefundService.refundUnfulfillablePayment(order.getId(), "Seat change: " + ex.getMessage());
      return Optional.of(order.getBookingId());
    }
    final List<Ticket> changed = SeatChangeRules.swap(booking, tickets, order.getFromSeatInstanceId(),
        order.getToSeatInstanceId());
    this.bookingRepository.save(booking);
    this.ticketRepository.saveAll(changed);
    order.setStatus(SeatChangeOrder.Status.COMPLETED);
    this.orderRepository.save(order);
    final List<UUID> oldSeat = List.of(order.getFromSeatInstanceId());
    // Trả ghế cũ sau commit: rollback mà đã trả thì booking còn trỏ vào ghế người khác mua được.
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCommit() {
        SeatChangeSettlementServiceImpl.this.seatReservationService.freeQuietly(oldSeat);
      }
    });
    log.info("Paid seat change applied orderId={} bookingId={}", order.getId(), booking.getId());
    return Optional.of(booking.getId());
  }
}
