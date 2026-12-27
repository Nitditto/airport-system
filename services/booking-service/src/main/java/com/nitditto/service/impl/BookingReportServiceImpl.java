package com.nitditto.service.impl;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ForbiddenException;
import feign.FeignException;
import com.nitditto.payload.dto.PaymentDTO;
import com.nitditto.payload.response.AirlineReportRow;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingReportService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class BookingReportServiceImpl implements BookingReportService {

  static final int MAX_DAYS = 92;
  private static final int BATCH_SIZE = 200;
  // Chỉ booking từng được thanh toán mới có thể có tiền: PENDING/EXPIRED chưa bao giờ trả.
  private static final Set<BookingStatus> MAYBE_PAID = Set.of(BookingStatus.CONFIRMED, BookingStatus.CANCELLED);
  private static final Set<PaymentStatus> COLLECTED = Set.of(PaymentStatus.SUCCESS, PaymentStatus.REFUNDED);

  private final BookingRepository bookingRepository;
  private final PaymentClient paymentClient;
  private final AirlineClient airlineClient;
  private final ZoneId zone;

  public BookingReportServiceImpl(final BookingRepository bookingRepository, final PaymentClient paymentClient,
      final AirlineClient airlineClient, @Value("${admin.stats.zone:Asia/Ho_Chi_Minh}") final String zone) {
    this.bookingRepository = bookingRepository;
    this.paymentClient = paymentClient;
    this.airlineClient = airlineClient;
    this.zone = ZoneId.of(zone);
  }

  @Override
  public List<AirlineReportRow> byAirline(final LocalDate from, final LocalDate to) {
    checkRange(from, to);
    // shortcut: tải một dòng (id, hãng, trạng thái) cho mỗi booking trong khoảng rồi gom ở Java, tiền lấy từ
    // payment-service theo lô 200; chuyển sang bảng tổng hợp khi mỗi khoảng báo cáo lên hàng trăm nghìn booking.
    return this.build(this.bookingRepository.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
        from.atStartOfDay(this.zone).toInstant(), to.plusDays(1).atStartOfDay(this.zone).toInstant()));
  }

  @Override
  public AirlineReportRow forOwner(final UUID ownerId, final LocalDate from, final LocalDate to) {
    checkRange(from, to);
    final AirlineResponse airline = this.ownedAirline(ownerId);
    final List<AirlineReportRow> report = this.build(this.bookingRepository
        .findByAirlineIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(airline.getId(),
            from.atStartOfDay(this.zone).toInstant(), to.plusDays(1).atStartOfDay(this.zone).toInstant()));
    return report.isEmpty()
        ? new AirlineReportRow(airline.getId(), airline.getIataCode(), airline.getName(), 0, 0, 0, 0, 0, 0d)
        : report.get(0);
  }

  // Owner chưa có hãng (airline-core 404 hoặc data null) -> 403, như danh sách booking của hãng.
  private AirlineResponse ownedAirline(final UUID ownerId) {
    try {
      final AirlineResponse airline = this.airlineClient.getAirlineByOwner(ownerId).getData();
      if (airline != null) {
        return airline;
      }
    } catch (final FeignException.NotFound ex) {
      // rơi xuống 403 bên dưới
    }
    throw new ForbiddenException("You do not own an airline");
  }

  private static void checkRange(final LocalDate from, final LocalDate to) {
    if (from == null || to == null || to.isBefore(from)) {
      throw new BusinessException("from and to are required and to must not be before from");
    }
    if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
      throw new BusinessException("The report covers at most " + MAX_DAYS + " days");
    }
  }

  private List<AirlineReportRow> build(final List<BookingRepository.AirlineStatus> rows) {
    final Map<UUID, Map<BookingStatus, Long>> counts = new HashMap<>();
    final List<BookingRepository.AirlineStatus> maybePaid = new ArrayList<>();
    for (final BookingRepository.AirlineStatus row : rows) {
      counts.computeIfAbsent(row.getAirlineId(), id -> new EnumMap<>(BookingStatus.class))
          .merge(row.getBookingStatus(), 1L, Long::sum);
      if (MAYBE_PAID.contains(row.getBookingStatus())) {
        maybePaid.add(row);
      }
    }
    final Map<UUID, Double> collected = this.collected(maybePaid);
    final Map<UUID, AirlineResponse> airlines = this.airlines(new ArrayList<>(counts.keySet()));
    final List<AirlineReportRow> report = new ArrayList<>(counts.size());
    counts.forEach((airlineId, byStatus) -> {
      final AirlineResponse airline = airlines.get(airlineId);
      report.add(new AirlineReportRow(airlineId, airline != null ? airline.getIataCode() : null,
          airline != null ? airline.getName() : null, byStatus.values().stream().mapToLong(Long::longValue).sum(),
          byStatus.getOrDefault(BookingStatus.CONFIRMED, 0L), byStatus.getOrDefault(BookingStatus.CANCELLED, 0L),
          byStatus.getOrDefault(BookingStatus.EXPIRED, 0L), byStatus.getOrDefault(BookingStatus.PENDING, 0L),
          collected.getOrDefault(airlineId, 0d)));
    });
    report.sort(Comparator.comparingDouble(AirlineReportRow::collected).reversed()
        .thenComparing(Comparator.comparingLong(AirlineReportRow::bookings).reversed()));
    return report;
  }

  // Lỗi payment-service để FeignException đi lên (502): báo cáo thiếu tiền mà không báo thì dễ đọc sai.
  // Chặng của hành trình dùng chung payment của chặng đầu (tổng cả chuyến): tính theo giá riêng của chặng cho đúng hãng.
  private Map<UUID, Double> collected(final List<BookingRepository.AirlineStatus> rows) {
    final List<UUID> ids = rows.stream().map(BookingReportServiceImpl::paymentKeyOf).distinct().toList();
    final Map<UUID, PaymentDTO> payments = new HashMap<>();
    for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
      payments.putAll(Objects.requireNonNullElse(this.paymentClient
          .getPaymentsByBookingIds(ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()))).getData(), Map.of()));
    }
    final Map<UUID, Double> collected = new HashMap<>();
    for (final BookingRepository.AirlineStatus row : rows) {
      final PaymentDTO payment = payments.get(paymentKeyOf(row));
      if (payment == null || !COLLECTED.contains(payment.getPaymentStatus())) {
        continue;
      }
      final Double amount = row.getTotalAmount() != null ? row.getTotalAmount() : payment.getAmount();
      if (amount != null) {
        collected.merge(row.getAirlineId(), amount, Double::sum);
      }
    }
    return collected;
  }

  private static UUID paymentKeyOf(final BookingRepository.AirlineStatus row) {
    return row.getPaymentBookingId() != null ? row.getPaymentBookingId() : row.getId();
  }

  // Thiếu tên hãng thì báo cáo vẫn đúng số liệu, chỉ hiện id: không làm hỏng cả báo cáo vì airline-core lỗi.
  private Map<UUID, AirlineResponse> airlines(final List<UUID> ids) {
    final Map<UUID, AirlineResponse> airlines = new HashMap<>();
    try {
      for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
        airlines.putAll(Objects.requireNonNullElse(this.airlineClient
            .getAirlinesByIds(ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()))).getData(), Map.of()));
      }
    } catch (final RuntimeException ex) {
      return Map.of();
    }
    return airlines;
  }
}
