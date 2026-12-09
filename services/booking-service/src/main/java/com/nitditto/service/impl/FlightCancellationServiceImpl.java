package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.model.Booking;
import com.nitditto.model.CancelledFlightInstance;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.CancelledFlightInstanceRepository;
import com.nitditto.service.BookingCancellationService;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.FlightCancellationService;
import com.nitditto.service.SeatReservationService;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class FlightCancellationServiceImpl implements FlightCancellationService {

  private static final List<BookingStatus> OPEN = List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED);
  private static final String REASON = "Flight cancelled by the airline";
  // Consumer đang xử lý bản ghi mới tạo; job quét chỉ nhặt bản ghi đã cũ hơn mức này.
  private static final Duration SWEEP_GRACE = Duration.ofMinutes(2);

  private final CancelledFlightInstanceRepository cancelledFlightInstanceRepository;
  private final BookingRepository bookingRepository;
  private final BookingRefundService bookingRefundService;
  private final BookingCancellationService bookingCancellationService;
  private final SeatReservationService seatReservationService;
  private final Clock clock;

  @Override
  @Transactional
  public void register(final UUID flightInstanceId) {
    final CancelledFlightInstance record = this.cancelledFlightInstanceRepository
        .findByFlightInstanceId(flightInstanceId)
        .orElseGet(() -> CancelledFlightInstance.builder().flightInstanceId(flightInstanceId).build());
    record.setCompletedAt(null);
    this.cancelledFlightInstanceRepository.save(record);
  }

  @Override
  public boolean process(final UUID flightInstanceId) {
    // Một chuyến chứa tối đa số ghế của máy bay booking nên lấy hết id một lần (không phân trang): booking vừa huỷ
    // rời tập kết quả, nên nếu phân trang theo offset sẽ bỏ sót.
    final List<UUID> bookingIds = this.bookingRepository.findIdsByFlightInstanceIdAndStatusIn(flightInstanceId, OPEN);
    int failed = 0;
    for (final UUID bookingId : bookingIds) {
      try {
        this.cancelOne(bookingId);
      } catch (final RuntimeException ex) {
        failed++;
        log.error("Could not cancel booking {} of cancelled flight {}: {}", bookingId, flightInstanceId,
            ex.getMessage(), ex);
      }
    }
    if (failed > 0) {
      log.warn("{} of {} booking(s) of cancelled flight {} still need a retry", failed, bookingIds.size(),
          flightInstanceId);
      return false;
    }
    this.cancelledFlightInstanceRepository.markCompleted(flightInstanceId, this.clock.instant());
    log.info("Cancelled {} booking(s) of cancelled flight {}", bookingIds.size(), flightInstanceId);
    return true;
  }

  @Override
  public int retryPending(final int batchSize) {
    final List<CancelledFlightInstance> pending = this.cancelledFlightInstanceRepository
        .findByCompletedAtIsNullAndCreatedAtBeforeOrderByCreatedAt(this.clock.instant().minus(SWEEP_GRACE),
            PageRequest.of(0, batchSize));
    int done = 0;
    for (final CancelledFlightInstance record : pending) {
      if (this.process(record.getFlightInstanceId())) {
        done++;
      }
    }
    return done;
  }

  // Hoàn tiền TRƯỚC khi đổi trạng thái: lỗi hoàn tiền để booking nguyên trạng và job quét thử lại. Yêu cầu hoàn là
  // idempotent theo payment nên thử lại sau khi lỡ commit huỷ vẫn an toàn.
  private void cancelOne(final UUID bookingId) {
    final Booking booking = this.bookingRepository.findById(bookingId).orElse(null);
    if (booking == null || !OPEN.contains(booking.getBookingStatus())) {
      return;
    }
    final boolean paid = booking.getBookingStatus() == BookingStatus.CONFIRMED;
    final BookingRefundService.Outcome refund = paid
        ? this.bookingRefundService.refundUnfulfillablePayment(bookingId, REASON)
        : BookingRefundService.Outcome.notApplicable();
    this.bookingCancellationService.markCancelled(bookingId, refund);
    if (booking.getSeatInstanceIds() == null || booking.getSeatInstanceIds().isEmpty()) {
      return;
    }
    if (paid) {
      this.seatReservationService.freeQuietly(booking.getSeatInstanceIds());
    } else {
      this.seatReservationService.releaseQuietly(booking.getUserId(), booking.getSeatInstanceIds());
    }
  }
}
