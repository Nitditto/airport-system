package com.nitditto.payload.event;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.CabinClassType;
import com.nitditto.enums.RefundStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Integration event: booking đổi trạng thái (topic {@code kafka.topics.booking-reservation-confirmed|cancelled|expired},
 * key = {@code bookingId}). Mang sẵn email liên hệ và dữ liệu hiển thị để notification-service gửi email mà không phải
 * gọi ngược service khác. {@code flightNumber}/{@code totalAmount}... có thể null nếu service nguồn không trả được.
 * {@code refundAmount}/{@code refundStatus} chỉ có khi huỷ: amount null = chưa thanh toán, 0 = vé không được hoàn,
 * status null = không có yêu cầu hoàn. {@code details} chỉ có ở event xác nhận đặt vé (dữ liệu tấm vé trong email).
 */
public record BookingReservationEvent(
    UUID eventId,
    Instant occurredAt,
    UUID bookingId,
    String bookingReference,
    BookingStatus status,
    String contactEmail,
    String flightNumber,
    String originCode,
    String destinationCode,
    LocalDateTime departureTime,
    Double totalAmount,
    List<String> passengerNames,
    Double refundAmount,
    RefundStatus refundStatus,
    TicketDetails details) {

  @SuppressWarnings("checkstyle:ParameterNumber")
  public static BookingReservationEvent of(final UUID bookingId, final String bookingReference,
      final BookingStatus status, final String contactEmail, final String flightNumber, final String originCode,
      final String destinationCode, final LocalDateTime departureTime, final Double totalAmount,
      final List<String> passengerNames, final Double refundAmount, final RefundStatus refundStatus) {
    return new BookingReservationEvent(EventIds.newEventId(), Instant.now(), bookingId, bookingReference, status,
        contactEmail, flightNumber, originCode, destinationCode, departureTime, totalAmount, passengerNames, refundAmount,
        refundStatus, null);
  }

  /**
   * Dữ liệu tấm vé cho email xác nhận; trường nào service nguồn không lấy được thì null/rỗng.
   * Ghế tính theo cả đơn vì booking chưa gắn ghế với từng hành khách.
   */
  public record TicketDetails(
      LocalDateTime arrivalTime,
      String duration,
      String airlineName,
      String fareName,
      CabinClassType cabinClass,
      List<TicketLine> tickets,
      List<String> seatNumbers,
      Integer checkedBagPieces,
      Double checkedBagMaxWeight,
      Double cabinBagMaxWeight,
      List<String> extras,
      Double seatAmount,
      Double extrasAmount) {
  }

  /** {@code seatNumber} null khi vé chưa gắn ghế (vé cũ của đơn nhiều khách). */
  public record TicketLine(String passengerName, String ticketNumber, String seatNumber) {
  }
}
