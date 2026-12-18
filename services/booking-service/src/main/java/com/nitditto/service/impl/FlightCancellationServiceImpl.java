package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.model.Booking;
import com.nitditto.model.CancelledFlightInstance;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.CancelledFlightInstanceRepository;
import com.nitditto.service.BookingCancellationService;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.FlightCancellationService;
import com.nitditto.service.SeatReservationService;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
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
  // Consumer đang xử lý bản ghi vừa chạm; job quét chỉ nhặt bản ghi im lặng lâu hơn mức này.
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
    // Sự kiện phát lại cho bản ghi đang dở: chạm updatedAt để job quét không chạy song song với consumer.
    this.cancelledFlightInstanceRepository.touch(flightInstanceId, this.clock.instant());
  }

  @Override
  public boolean process(final UUID flightInstanceId) {
    // Một chuyến chứa tối đa số ghế của máy bay booking nên lấy hết id một lần (không phân trang): booking vừa huỷ
    // rời tập kết quả, nên nếu phân trang theo offset sẽ bỏ sót.
    final List<UUID> bookingIds = this.bookingRepository.findIdsByFlightInstanceIdAndStatusIn(flightInstanceId, OPEN);
    // Nạp booking và payment theo lô; trong vòng lặp chỉ còn lời gọi hoàn tiền (một payment một yêu cầu).
    final List<Booking> bookings = this.bookingRepository.findAllById(bookingIds);
    final List<UUID> paidIds = bookings.stream().filter(b -> b.getBookingStatus() == BookingStatus.CONFIRMED)
        .map(Booking::getId).toList();
    final Map<UUID, PaymentDTO> paymentByBookingId = this.paidPaymentsOf(paidIds);
    int failed = 0;
    for (final Booking booking : bookings) {
      try {
        this.cancelOne(booking, paymentByBookingId.get(booking.getId()));
      } catch (final RuntimeException ex) {
        failed++;
        log.error("Could not cancel booking {} of cancelled flight {}: {}", booking.getId(), flightInstanceId,
            ex.getMessage(), ex);
      }
    }
    if (failed > 0) {
      log.warn("{} of {} booking(s) of cancelled flight {} still need a retry", failed, bookings.size(),
          flightInstanceId);
      // Chạm updatedAt để lần quét sau ưu tiên các chuyến khác trước.
      this.cancelledFlightInstanceRepository.touch(flightInstanceId, this.clock.instant());
      return false;
    }
    this.cancelledFlightInstanceRepository.markCompleted(flightInstanceId, this.clock.instant());
    log.info("Cancelled {} booking(s) of cancelled flight {}", bookings.size(), flightInstanceId);
    return true;
  }

  @Override
  public int retryPending(final int batchSize) {
    final List<CancelledFlightInstance> pending = this.cancelledFlightInstanceRepository
        .findByCompletedAtIsNullAndUpdatedAtBeforeOrderByUpdatedAt(this.clock.instant().minus(SWEEP_GRACE),
            PageRequest.of(0, batchSize));
    int done = 0;
    for (final CancelledFlightInstance record : pending) {
      if (this.process(record.getFlightInstanceId())) {
        done++;
      }
    }
    return done;
  }

  private Map<UUID, PaymentDTO> paidPaymentsOf(final List<UUID> paidBookingIds) {
    return paidBookingIds.isEmpty() ? Map.of() : this.bookingRefundService.findPayments(paidBookingIds);
  }

  // Hoàn tiền TRƯỚC khi đổi trạng thái: lỗi hoàn tiền (ném ra) để booking nguyên trạng và job quét thử lại. Yêu cầu hoàn
  // là idempotent theo payment nên thử lại sau khi lỡ commit huỷ vẫn an toàn. Hoàn tiền trả về FAILED/PENDING thì vẫn
  // huỷ: hãng đã huỷ chuyến nên khách không được còn thấy vé hiệu lực; khoản hoàn dở đã có bản ghi ở payment-service
  // để admin retry.
  private void cancelOne(final Booking booking, final PaymentDTO payment) {
    if (!OPEN.contains(booking.getBookingStatus())) {
      return;
    }
    final boolean paid = booking.getBookingStatus() == BookingStatus.CONFIRMED;
    final BookingRefundService.Outcome refund = paid
        ? this.bookingRefundService.refundUnfulfillablePayment(booking.getId(), payment, REASON)
        : BookingRefundService.Outcome.notApplicable();
    if (refund.status() == RefundStatus.FAILED) {
      log.error("Refund for booking {} of a cancelled flight FAILED; an admin must retry it", booking.getId());
    }
    this.bookingCancellationService.markCancelled(booking.getId(), refund);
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
