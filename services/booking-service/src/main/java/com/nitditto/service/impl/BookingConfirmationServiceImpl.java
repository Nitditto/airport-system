package com.nitditto.service.impl;

import com.nitditto.client.PaymentClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.event.BookingStatusChangedEvent;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.PaidBookingNotConfirmableException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Booking;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingConfirmationService;
import com.nitditto.service.PaymentWindow;
import com.nitditto.service.SeatReservationService;
import com.nitditto.service.TicketService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mỗi method chạy trong transaction RIÊNG (REQUIRES_NEW): được gọi cả từ webhook của payment-service lẫn từ việc
 * tự đối soát khi đọc danh sách booking (lúc đó transaction ngoài là read-only và không ghi được).
 */
@Slf4j
@Service
public class BookingConfirmationServiceImpl implements BookingConfirmationService {

  private final BookingRepository bookingRepository;
  private final TicketService ticketService;
  private final PaymentClient paymentClient;
  private final SeatReservationService seatReservationService;
  private final Clock clock;
  private final PaymentWindow paymentWindow;
  private final ApplicationEventPublisher eventPublisher;

  public BookingConfirmationServiceImpl(final BookingRepository bookingRepository,
      final TicketService ticketService, final PaymentClient paymentClient,
      final SeatReservationService seatReservationService, final Clock clock,
      final PaymentWindow paymentWindow, final ApplicationEventPublisher eventPublisher) {
    this.bookingRepository = bookingRepository;
    this.ticketService = ticketService;
    this.paymentClient = paymentClient;
    this.seatReservationService = seatReservationService;
    this.clock = clock;
    this.paymentWindow = paymentWindow;
    this.eventPublisher = eventPublisher;
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public BookingStatus confirmPayment(final UUID bookingId) {
    final Booking booking = this.lock(bookingId);
    if (booking.getTripId() != null) {
      return this.confirmTrip(booking.getTripId());
    }
    if (booking.getBookingStatus() == BookingStatus.CONFIRMED) {
      return BookingStatus.CONFIRMED;
    }
    if (booking.getBookingStatus() != BookingStatus.PENDING) {
      // paymentId chỉ được gán khi booking từng được xác nhận: null nghĩa là tiền (nếu có) về SAU khi booking đã huỷ/hết hạn,
      // chưa từng được dùng cho vé nào nên phải hoàn. Có paymentId thì đây là event gửi lại của booking đã xác nhận rồi
      // huỷ: tiền đã được xử lý theo chính sách hoàn vé, không được hoàn thêm.
      if (booking.getPaymentId() == null) {
        final PaymentDTO late = this.findPayment(bookingId);
        if (late != null && late.getPaymentStatus() == PaymentStatus.SUCCESS) {
          throw new PaidBookingNotConfirmableException(bookingId, late.getId(), booking.getBookingStatus(),
              "Booking is " + booking.getBookingStatus() + " but a payment was received: it must be refunded");
        }
      }
      throw new BusinessException("Booking is " + booking.getBookingStatus() + " and cannot be confirmed");
    }

    final PaymentDTO payment = this.findPayment(bookingId);
    if (payment == null || payment.getPaymentStatus() != PaymentStatus.SUCCESS) {
      throw new BusinessException("Booking has no successful payment");
    }

    // Chốt ghế trước: nếu ghế đã bị người khác lấy (hold hết hạn trước khi thanh toán xong) thì không xác nhận,
    // tránh hai người cùng có vé cho một ghế. Khách đã trả tiền nên ném lỗi riêng để hoàn tiền.
    if (booking.getSeatInstanceIds() != null && !booking.getSeatInstanceIds().isEmpty()) {
      try {
        this.seatReservationService.confirmBooked(booking.getUserId(), booking.getSeatInstanceIds());
      } catch (final PaidBookingNotConfirmableException ex) {
        throw ex;
      } catch (final BusinessException ex) {
        throw new PaidBookingNotConfirmableException(bookingId, payment.getId(), booking.getBookingStatus(),
            "Seats can no longer be confirmed for a paid booking: it must be refunded");
      }
    }
    booking.setBookingStatus(BookingStatus.CONFIRMED);
    booking.setPaymentId(payment.getId());
    booking.setTicketIssued(true);
    this.bookingRepository.save(booking);
    this.ticketService.issueTicketsForBooking(bookingId);
    this.eventPublisher.publishEvent(new BookingStatusChangedEvent(bookingId, BookingStatus.CONFIRMED));
    log.info("Booking {} confirmed after successful payment {}", booking.getBookingReference(), payment.getId());
    return BookingStatus.CONFIRMED;
  }

  /**
   * Cả hành trình xác nhận cùng lúc vì chỉ có một khoản thanh toán: chốt ghế từng chặng, chặng nào hỏng thì trả ghế các
   * chặng đã chốt và ném lỗi trên chặng đầu (giữ payment) để hoàn toàn bộ.
   */
  private BookingStatus confirmTrip(final UUID tripId) {
    final List<Booking> legs = this.bookingRepository.findByTripIdForUpdate(tripId);
    final Booking lead = legs.stream().filter(b -> b.getPaymentBookingId() == null).findFirst()
        .orElseThrow(() -> new BusinessException("Trip " + tripId + " has no leading booking"));
    if (legs.stream().allMatch(b -> b.getBookingStatus() == BookingStatus.CONFIRMED)) {
      return BookingStatus.CONFIRMED;
    }
    final Booking closed = legs.stream().filter(b -> b.getBookingStatus() != BookingStatus.PENDING
        && b.getBookingStatus() != BookingStatus.CONFIRMED).findFirst().orElse(null);
    if (closed != null) {
      if (lead.getPaymentId() == null) {
        final PaymentDTO late = this.findPayment(lead.getId());
        if (late != null && late.getPaymentStatus() == PaymentStatus.SUCCESS) {
          throw new PaidBookingNotConfirmableException(lead.getId(), late.getId(), closed.getBookingStatus(),
              "A leg of the trip is " + closed.getBookingStatus() + " but a payment was received: it must be refunded");
        }
      }
      throw new BusinessException("A leg of the trip is " + closed.getBookingStatus() + " and cannot be confirmed");
    }
    final PaymentDTO payment = this.findPayment(lead.getId());
    if (payment == null || payment.getPaymentStatus() != PaymentStatus.SUCCESS) {
      throw new BusinessException("Booking has no successful payment");
    }
    final List<Booking> pending = legs.stream().filter(b -> b.getBookingStatus() == BookingStatus.PENDING).toList();
    final List<UUID> confirmedSeats = new ArrayList<>();
    for (final Booking leg : pending) {
      if (leg.getSeatInstanceIds() == null || leg.getSeatInstanceIds().isEmpty()) {
        continue;
      }
      try {
        this.seatReservationService.confirmBooked(leg.getUserId(), leg.getSeatInstanceIds());
        confirmedSeats.addAll(leg.getSeatInstanceIds());
      } catch (final BusinessException ex) {
        if (!confirmedSeats.isEmpty()) {
          this.seatReservationService.freeQuietly(confirmedSeats);
        }
        throw new PaidBookingNotConfirmableException(lead.getId(), payment.getId(), lead.getBookingStatus(),
            "Seats can no longer be confirmed for a leg of a paid trip: it must be refunded");
      }
    }
    for (final Booking leg : pending) {
      leg.setBookingStatus(BookingStatus.CONFIRMED);
      leg.setPaymentId(payment.getId());
      leg.setTicketIssued(true);
      this.bookingRepository.save(leg);
      this.ticketService.issueTicketsForBooking(leg.getId());
      this.eventPublisher.publishEvent(new BookingStatusChangedEvent(leg.getId(), BookingStatus.CONFIRMED));
    }
    log.info("Trip {} ({} legs) confirmed after successful payment {}", tripId, legs.size(), payment.getId());
    return BookingStatus.CONFIRMED;
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public BookingStatus expireIfStale(final UUID bookingId) {
    final Booking booking = this.lock(bookingId);
    // Kiểm hạn trước: booking còn hạn không cần hỏi payment-service (lời gọi HTTP trong lúc giữ khoá hàng).
    if (!this.isDue(booking)) {
      return booking.getBookingStatus();
    }
    return this.expireUnlessPaid(booking, this.findPayment(booking.paymentKey()));
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public BookingStatus expireIfStale(final UUID bookingId, final PaymentDTO payment) {
    final Booking booking = this.lock(bookingId);
    return this.isDue(booking) ? this.expireUnlessPaid(booking, payment) : booking.getBookingStatus();
  }

  private boolean isDue(final Booking booking) {
    final Instant deadline = this.paymentWindow.expiresAt(booking);
    return booking.getBookingStatus() == BookingStatus.PENDING
        && (deadline == null || !this.clock.instant().isBefore(deadline));
  }

  private BookingStatus expireUnlessPaid(final Booking booking, final PaymentDTO payment) {
    final UUID bookingId = booking.getId();
    if (payment != null && payment.getPaymentStatus() == PaymentStatus.SUCCESS) {
      return BookingStatus.PENDING;
    }

    booking.setBookingStatus(BookingStatus.EXPIRED);
    this.bookingRepository.save(booking);
    this.ticketService.expireTicketsForBooking(bookingId);
    this.eventPublisher.publishEvent(new BookingStatusChangedEvent(bookingId, BookingStatus.EXPIRED));
    if (booking.getSeatInstanceIds() != null && !booking.getSeatInstanceIds().isEmpty()) {
      this.seatReservationService.releaseQuietly(booking.getUserId(), booking.getSeatInstanceIds());
    }
    log.info("Booking {} expired: no successful payment within {}", booking.getBookingReference(), this.paymentWindow.duration());
    return BookingStatus.EXPIRED;
  }

  private Booking lock(final UUID bookingId) {
    return this.bookingRepository.findByIdForUpdate(bookingId)
        .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", bookingId));
  }

  private PaymentDTO findPayment(final UUID bookingId) {
    return this.paymentClient.getPaymentsByBookingIds(List.of(bookingId)).getData().get(bookingId);
  }
}
