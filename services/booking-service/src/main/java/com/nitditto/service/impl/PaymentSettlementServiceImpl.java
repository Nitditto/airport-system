package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.exception.PaidBookingNotConfirmableException;
import com.nitditto.service.BookingConfirmationService;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.SeatChangeSettlementService;
import com.nitditto.service.PaymentSettlementService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentSettlementServiceImpl implements PaymentSettlementService {

  private final BookingConfirmationService bookingConfirmationService;
  private final BookingRefundService bookingRefundService;
  private final SeatChangeSettlementService seatChangeSettlementService;

  @Override
  public BookingStatus settle(final UUID bookingId) {
    // Id của đơn đổi ghế (thanh toán phần chênh) đi chung kênh với id booking.
    if (this.seatChangeSettlementService.settleIfSeatChange(bookingId).isPresent()) {
      return BookingStatus.CONFIRMED;
    }
    try {
      return this.bookingConfirmationService.confirmPayment(bookingId);
    } catch (final PaidBookingNotConfirmableException ex) {
      log.warn("Booking {} is {} but payment {} succeeded: refunding the customer", bookingId, ex.getBookingStatus(),
          ex.getPaymentId());
      // Lỗi gọi payment-service nổi lên: Kafka retry; đường HTTP của payment-service chỉ ghi log (Kafka vẫn giữ event).
      // Với hành trình, id trong lỗi là chặng đầu (chặng giữ payment), có thể khác id được gọi.
      this.bookingRefundService.refundUnfulfillablePayment(ex.getBookingId(), ex.getMessage());
      return ex.getBookingStatus();
    }
  }
}
