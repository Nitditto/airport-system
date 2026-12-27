package com.nitditto.service.impl;

import com.nitditto.enums.AdminRefundMode;

import com.nitditto.client.FlightClient;
import com.nitditto.mapper.FlightInstanceTimes;
import com.nitditto.client.PaymentClient;
import com.nitditto.client.PricingClient;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.enums.RefundStatus;
import com.nitditto.model.Booking;
import com.nitditto.model.SeatChangeOrder;
import com.nitditto.repository.SeatChangeOrderRepository;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.request.RefundRequest;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FareRulesResponse;
import com.nitditto.payload.response.FlightInstanceResponse;
import com.nitditto.payload.response.RefundResponse;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.RefundPolicy;
import feign.FeignException;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookingRefundServiceImpl implements BookingRefundService {

  private static final int PAYMENT_BATCH = 200;

  private final PaymentClient paymentClient;
  private final PricingClient pricingClient;
  private final FlightClient flightClient;
  private final SeatChangeOrderRepository seatChangeOrderRepository;
  private final Clock clock;

  @Override
  public Outcome refundForCancellation(final Booking booking, final UUID requesterUserId) {
    return this.refundPaidBooking(booking, List.of(booking), payment -> RefundPolicy.evaluate(
            this.fareRulesOf(booking), payment.getAmount(), this.departureOf(booking), this.clock.instant()),
        "Booking " + booking.getBookingReference() + " cancelled by the customer", requesterUserId);
  }

  @Override
  public Outcome refundTripForCancellation(final List<Booking> legs, final UUID requesterUserId) {
    final Booking lead = leadOf(legs);
    return this.refundPaidBooking(lead, legs, payment -> this.tripPolicy(legs),
        "Trip of booking " + lead.getBookingReference() + " cancelled by the customer", requesterUserId);
  }

  @Override
  public Outcome refundTripForAdminCancellation(final List<Booking> legs, final AdminRefundMode mode,
      final String reason, final UUID actorId) {
    if (mode == AdminRefundMode.NONE) {
      return new Outcome(0.0, null, "Cancelled by an administrator without a refund");
    }
    final Booking lead = leadOf(legs);
    final Function<PaymentDTO, RefundPolicy.Decision> decide = mode == AdminRefundMode.FULL
        ? payment -> new RefundPolicy.Decision(payment.getAmount(), "Refunded in full by an administrator")
        : payment -> this.tripPolicy(legs);
    return this.refundPaidBooking(lead, legs, decide, truncate("Trip of booking " + lead.getBookingReference()
        + " cancelled by an administrator: " + reason, 255), actorId);
  }

  private static Booking leadOf(final List<Booking> legs) {
    return legs.stream().filter(b -> b.getPaymentBookingId() == null).findFirst().orElse(legs.get(0));
  }

  // Mỗi chặng hoàn theo luật vé và giá riêng của nó: chặng đã bay hoặc quá hạn hoàn thì 0, các chặng khác vẫn hoàn.
  private RefundPolicy.Decision tripPolicy(final List<Booking> legs) {
    final ApiResponse<Map<UUID, FlightInstanceResponse>> response = this.flightClient.getFlightInstancesByIds(
        legs.stream().map(Booking::getFlightInstanceId).distinct().toList());
    final Map<UUID, FlightInstanceResponse> flights = response == null || response.getData() == null
        ? Map.of() : response.getData();
    double total = 0;
    String firstNote = null;
    for (final Booking leg : legs) {
      final RefundPolicy.Decision decision = RefundPolicy.evaluate(this.fareRulesOf(leg),
          leg.getTotalAmount() == null ? 0.0 : leg.getTotalAmount(),
          FlightInstanceTimes.departureInstant(flights.get(leg.getFlightInstanceId())), this.clock.instant());
      total += decision.amount();
      firstNote = firstNote == null ? decision.note() : firstNote;
    }
    return total > 0 ? new RefundPolicy.Decision(total, "Refunded according to the fare rules of each flight")
        : new RefundPolicy.Decision(0.0, firstNote);
  }

  @Override
  public Outcome refundForAdminCancellation(final Booking booking, final AdminRefundMode mode, final String reason,
      final UUID actorId) {
    if (mode == AdminRefundMode.NONE) {
      return new Outcome(0.0, null, "Cancelled by an administrator without a refund");
    }
    final Function<PaymentDTO, RefundPolicy.Decision> decide = mode == AdminRefundMode.FULL
        ? payment -> new RefundPolicy.Decision(payment.getAmount(), "Refunded in full by an administrator")
        : payment -> RefundPolicy.evaluate(this.fareRulesOf(booking), payment.getAmount(), this.departureOf(booking),
            this.clock.instant());
    return this.refundPaidBooking(booking, List.of(booking), decide, truncate("Booking " + booking.getBookingReference()
        + " cancelled by an administrator: " + reason, 255), actorId);
  }

  private Outcome refundPaidBooking(final Booking booking, final List<Booking> legs,
      final Function<PaymentDTO, RefundPolicy.Decision> decide, final String refundReason, final UUID requesterUserId) {
    final PaymentDTO payment = this.findPayment(booking.getId());
    if (payment == null || payment.getPaymentStatus() == null || payment.getAmount() == null) {
      log.warn("Confirmed booking {} has no payment record to refund", booking.getBookingReference());
      return new Outcome(null, null, "No successful payment was found for this booking, so nothing was refunded");
    }
    if (payment.getPaymentStatus() == PaymentStatus.REFUNDED) {
      // Lần huỷ trước đã hoàn tiền xong nhưng chưa kịp ghi trạng thái huỷ: không hoàn lần hai.
      return new Outcome(null, RefundStatus.SUCCESS, "A refund was already issued for this booking");
    }
    if (payment.getPaymentStatus() != PaymentStatus.SUCCESS) {
      return new Outcome(null, null, "No successful payment was found for this booking, so nothing was refunded");
    }
    final RefundPolicy.Decision decision = decide.apply(payment);
    if (!decision.refundable()) {
      log.info("No refund for booking {}: {}", booking.getBookingReference(), decision.note());
      return new Outcome(0.0, null, decision.note());
    }
    // Lỗi ở đây (payment-service down...) nổi lên: booking CHƯA bị huỷ, người dùng thử lại được.
    final RefundResponse refund = this.paymentClient.requestRefund(RefundRequest.builder()
        .bookingId(booking.getId()).amount(decision.amount()).reason(refundReason)
        .requestedBy(requesterUserId == null ? null : requesterUserId.toString()).build()).getData();
    for (final Booking leg : legs) {
      this.refundSeatChanges(leg, refundReason, requesterUserId);
    }
    return new Outcome(decision.amount(), refund.getStatus(), noteFor(decision, refund));
  }

  /**
   * Huỷ có hoàn tiền thì phụ thu đổi ghế đã trả được hoàn đủ (không trừ phí huỷ lần hai). payment-service giữ mỗi lần
   * đổi ghế như một khoản riêng, nên hoàn theo id đơn đổi ghế.
   */
  private void refundSeatChanges(final Booking booking, final String reason, final UUID requesterUserId) {
    final List<UUID> orderIds = this.seatChangeOrderRepository
        .findByBookingIdAndStatus(booking.getId(), SeatChangeOrder.Status.COMPLETED).stream()
        .map(SeatChangeOrder::getId).toList();
    if (orderIds.isEmpty()) {
      return;
    }
    final Map<UUID, PaymentDTO> payments = this.findPayments(orderIds);
    // shortcut: payment-service chưa có API hoàn theo lô, mỗi lần đổi ghế có phụ thu một lời gọi (thường 1-2); thêm API
    // lô khi số lần đổi ghế mỗi đơn lớn lên.
    for (final UUID orderId : orderIds) {
      final PaymentDTO payment = payments.get(orderId);
      if (payment == null || payment.getPaymentStatus() != PaymentStatus.SUCCESS || payment.getAmount() == null) {
        continue;
      }
      this.paymentClient.requestRefund(RefundRequest.builder().bookingId(orderId).amount(payment.getAmount())
          .reason(truncate(reason + " (seat change)", 255))
          .requestedBy(requesterUserId == null ? null : requesterUserId.toString()).build());
    }
  }

  @Override
  public Outcome refundUnfulfillablePayment(final UUID bookingId, final String reason) {
    return this.refundUnfulfillablePayment(bookingId, this.findPayment(bookingId), reason);
  }

  @Override
  public Map<UUID, PaymentDTO> findPayments(final Collection<UUID> bookingIds) {
    final List<UUID> ids = bookingIds.stream().distinct().toList();
    final Map<UUID, PaymentDTO> payments = new HashMap<>();
    for (int from = 0; from < ids.size(); from += PAYMENT_BATCH) {
      final ApiResponse<Map<UUID, PaymentDTO>> response = this.paymentClient
          .getPaymentsByBookingIds(ids.subList(from, Math.min(from + PAYMENT_BATCH, ids.size())));
      if (response != null && response.getData() != null) {
        payments.putAll(response.getData());
      }
    }
    return payments;
  }

  @Override
  public Outcome refundUnfulfillablePayment(final UUID bookingId, final PaymentDTO payment, final String reason) {
    if (payment != null && payment.getPaymentStatus() == PaymentStatus.REFUNDED) {
      // Lần trước đã hoàn xong nhưng chưa kịp ghi trạng thái huỷ: không hoàn lần hai, vẫn báo khách đã hoàn.
      return new Outcome(payment.getAmount(), RefundStatus.SUCCESS, "A refund was already issued for this booking");
    }
    if (payment == null || payment.getPaymentStatus() != PaymentStatus.SUCCESS) {
      log.info("No refund needed for booking {}: payment is {}", bookingId,
          payment == null ? "missing" : payment.getPaymentStatus());
      return Outcome.notApplicable();
    }
    if (payment.getAmount() == null || payment.getAmount() <= 0) {
      log.error("Booking {} has a successful payment {} with no refundable amount; check it manually", bookingId,
          payment.getId());
      return Outcome.notApplicable();
    }
    final RefundResponse refund = this.paymentClient.requestRefund(RefundRequest.builder().bookingId(bookingId)
        .amount(payment.getAmount()).reason(truncate("Booking could not be fulfilled: " + reason, 255))
        .requestedBy("system").build()).getData();
    if (refund.getStatus() == RefundStatus.SUCCESS) {
      log.warn("Refunded {} in full for unfulfillable booking {} (payment {})", payment.getAmount(), bookingId,
          payment.getId());
    } else {
      log.error("Refund for unfulfillable booking {} (payment {}) is {}: it needs manual follow-up", bookingId,
          payment.getId(), refund.getStatus());
    }
    return new Outcome(payment.getAmount(), refund.getStatus(), "Refunded in full because the booking could not be "
        + "fulfilled");
  }

  private static String truncate(final String text, final int max) {
    return text.length() <= max ? text : text.substring(0, max);
  }

  private static String noteFor(final RefundPolicy.Decision decision, final RefundResponse refund) {
    if (refund.getStatus() == RefundStatus.SUCCESS) {
      return decision.note();
    }
    // PENDING/FAILED: hãng xử lý tiếp; khách không cần làm gì thêm.
    return decision.note() + ". The refund could not be completed automatically and will be processed manually";
  }

  private PaymentDTO findPayment(final UUID bookingId) {
    final ApiResponse<Map<UUID, PaymentDTO>> response = this.paymentClient.getPaymentsByBookingIds(List.of(bookingId));
    return response == null || response.getData() == null ? null : response.getData().get(bookingId);
  }

  /** Fare không có rules (404 từ pricing-service) = không hoàn; lỗi khác nổi lên (không đoán chính sách khi chưa biết). */
  private FareRulesResponse fareRulesOf(final Booking booking) {
    if (booking.getFareRefundable() != null) {
      return FareRulesResponse.builder().isRefundable(booking.getFareRefundable())
          .cancellationFee(booking.getFareCancellationFee())
          .refundDeadlineDays(booking.getFareRefundDeadlineDays()).build();
    }
    if (booking.getFareId() == null) {
      return null;
    }
    try {
      final ApiResponse<FareRulesResponse> response = this.pricingClient.getFareRulesByFareId(booking.getFareId());
      return response == null ? null : response.getData();
    } catch (final FeignException.NotFound ex) {
      return null;
    }
  }

  private Instant departureOf(final Booking booking) {
    final ResponseEntity<ApiResponse<FlightInstanceResponse>> response =
        this.flightClient.getFlightInstance(booking.getFlightInstanceId());
    final FlightInstanceResponse flight = response.getBody() == null ? null : response.getBody().getData();
    return FlightInstanceTimes.departureInstant(flight);
  }
}
