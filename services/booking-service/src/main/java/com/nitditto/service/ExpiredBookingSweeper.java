package com.nitditto.service;

import com.nitditto.client.PaymentClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.model.Booking;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.repository.BookingRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Định kỳ chuyển booking PENDING đã quá hạn thanh toán sang EXPIRED (nhả ghế, phát event gửi email). Trước đây booking
 * chỉ hết hạn khi có người đọc lại nó. Payment của cả lô lấy bằng một lời gọi batch; mỗi booking được khoá và kiểm lại
 * trong transaction riêng nên một booking lỗi không chặn các booking khác, và nhiều instance cùng chạy vẫn an toàn.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "booking.expiry-sweep.enabled", havingValue = "true", matchIfMissing = true)
public class ExpiredBookingSweeper {

  private final BookingRepository bookingRepository;
  private final BookingConfirmationService bookingConfirmationService;
  private final PaymentClient paymentClient;
  private final PaymentWindow paymentWindow;
  private final Clock clock;
  private final int batchSize;

  @SuppressWarnings("checkstyle:ParameterNumber")
  public ExpiredBookingSweeper(final BookingRepository bookingRepository,
      final BookingConfirmationService bookingConfirmationService, final PaymentClient paymentClient,
      final PaymentWindow paymentWindow, final Clock clock,
      @Value("${booking.expiry-sweep.batch-size:50}") final int batchSize) {
    this.bookingRepository = bookingRepository;
    this.bookingConfirmationService = bookingConfirmationService;
    this.paymentClient = paymentClient;
    this.paymentWindow = paymentWindow;
    this.clock = clock;
    this.batchSize = batchSize;
  }

  @Scheduled(fixedDelayString = "${booking.expiry-sweep.interval-ms:60000}",
      initialDelayString = "${booking.expiry-sweep.interval-ms:60000}")
  public void run() {
    try {
      final int expired = this.sweepOnce();
      if (expired > 0) {
        log.info("Expired {} unpaid booking(s)", expired);
      }
    } catch (final RuntimeException ex) {
      // vd. payment-service không phản hồi: không biết booking nào đã trả tiền nên không hết hạn booking nào, lượt sau thử lại.
      log.error("Expired booking sweep failed: {}", ex.getMessage(), ex);
    }
  }

  /** Một lượt quét; trả số booking đã chuyển sang EXPIRED. */
  public int sweepOnce() {
    final List<UUID> due = this.bookingRepository.findIdsByStatusCreatedBefore(BookingStatus.PENDING,
        this.clock.instant().minus(this.paymentWindow.duration()), PageRequest.of(0, this.batchSize));
    if (due.isEmpty()) {
      return 0;
    }
    // Chặng sau của hành trình không có payment riêng: tra theo payment của chặng đầu, kẻo hết hạn chặng đã trả tiền.
    final Map<UUID, UUID> paymentKeys = this.bookingRepository.findAllById(due).stream()
        .collect(Collectors.toMap(Booking::getId, Booking::paymentKey));
    final Map<UUID, PaymentDTO> payments = this.paymentClient
        .getPaymentsByBookingIds(due.stream().map(id -> paymentKeys.getOrDefault(id, id)).distinct().toList())
        .getData();
    int expired = 0;
    for (final UUID bookingId : due) {
      try {
        if (this.bookingConfirmationService.expireIfStale(bookingId,
            payments.get(paymentKeys.getOrDefault(bookingId, bookingId)))
            == BookingStatus.EXPIRED) {
          expired++;
        }
      } catch (final RuntimeException ex) {
        log.warn("Could not expire booking bookingId={}: {}", bookingId, ex.getMessage());
      }
    }
    return expired;
  }
}
