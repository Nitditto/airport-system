package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.payload.response.BookingStatsResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingStatsService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class BookingStatsServiceImpl implements BookingStatsService {

  static final int MAX_DAYS = 90;

  private final BookingRepository bookingRepository;
  private final Clock clock;
  private final ZoneId zone;

  public BookingStatsServiceImpl(final BookingRepository bookingRepository, final Clock clock,
      @Value("${admin.stats.zone:Asia/Ho_Chi_Minh}") final String zone) {
    this.bookingRepository = bookingRepository;
    this.clock = clock;
    this.zone = ZoneId.of(zone);
  }

  @Override
  public BookingStatsResponse stats(final int days) {
    if (days < 1 || days > MAX_DAYS) {
      throw new BusinessException("days must be between 1 and " + MAX_DAYS);
    }
    final LocalDate today = LocalDate.now(this.clock.withZone(this.zone));
    final LocalDate first = today.minusDays(days - 1L);
    final Map<LocalDate, Map<BookingStatus, Long>> byDay = new LinkedHashMap<>();
    for (LocalDate date = first; !date.isAfter(today); date = date.plusDays(1)) {
      byDay.put(date, zeros());
    }
    // shortcut: tải một dòng (createdAt, status) cho mỗi booking trong cửa sổ để gom theo ngày ở Java, tránh hàm ngày
    // của SQL phụ thuộc múi giờ lưu trữ; chuyển sang bảng tổng hợp khi số booking mỗi ngày lên hàng chục nghìn.
    for (final BookingRepository.CreatedStatus row
        : this.bookingRepository.findByCreatedAtGreaterThanEqual(first.atStartOfDay(this.zone).toInstant())) {
      final Map<BookingStatus, Long> counts = byDay.get(row.getCreatedAt().atZone(this.zone).toLocalDate());
      if (counts != null) {
        counts.merge(row.getBookingStatus(), 1L, Long::sum);
      }
    }
    final Map<BookingStatus, Long> byStatus = zeros();
    this.bookingRepository.countGroupByStatus().forEach(row -> byStatus.put(row.getStatus(), row.getTotal()));
    final List<BookingStatsResponse.Day> daily = new ArrayList<>(byDay.size());
    byDay.forEach((date, counts) -> daily.add(new BookingStatsResponse.Day(date, counts)));
    return new BookingStatsResponse(byStatus, daily);
  }

  private static Map<BookingStatus, Long> zeros() {
    final Map<BookingStatus, Long> counts = new EnumMap<>(BookingStatus.class);
    for (final BookingStatus status : BookingStatus.values()) {
      counts.put(status, 0L);
    }
    return counts;
  }
}
