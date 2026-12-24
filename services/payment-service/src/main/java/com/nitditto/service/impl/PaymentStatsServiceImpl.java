package com.nitditto.service.impl;

import com.nitditto.enums.PaymentStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.repository.PaymentRepository;
import com.nitditto.service.PaymentStats;
import com.nitditto.service.PaymentStatsService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PaymentStatsServiceImpl implements PaymentStatsService {

  static final int MAX_DAYS = 90;
  private static final Set<PaymentStatus> COLLECTED = EnumSet.of(PaymentStatus.SUCCESS, PaymentStatus.REFUNDED);

  private final PaymentRepository paymentRepository;
  private final Clock clock;
  private final ZoneId zone;

  public PaymentStatsServiceImpl(final PaymentRepository paymentRepository, final Clock clock,
      @Value("${admin.stats.zone:Asia/Ho_Chi_Minh}") final String zone) {
    this.paymentRepository = paymentRepository;
    this.clock = clock;
    this.zone = ZoneId.of(zone);
  }

  @Override
  public PaymentStats stats(final int days) {
    if (days < 1 || days > MAX_DAYS) {
      throw new BusinessException("days must be between 1 and " + MAX_DAYS);
    }
    final LocalDate today = LocalDate.now(this.clock.withZone(this.zone));
    final LocalDate first = today.minusDays(days - 1L);
    final Map<LocalDate, double[]> byDay = new LinkedHashMap<>();
    for (LocalDate date = first; !date.isAfter(today); date = date.plusDays(1)) {
      byDay.put(date, new double[2]);
    }
    // shortcut: tải một dòng (createdAt, amount) cho mỗi payment đã thu trong cửa sổ để gom theo ngày ở Java, tránh hàm
    // ngày của SQL phụ thuộc múi giờ lưu trữ; chuyển sang bảng tổng hợp khi số payment mỗi ngày lên hàng chục nghìn.
    for (final PaymentRepository.CreatedAmount row : this.paymentRepository
        .findByStatusInAndCreatedAtGreaterThanEqual(COLLECTED, first.atStartOfDay(this.zone).toInstant())) {
      final double[] day = byDay.get(row.getCreatedAt().atZone(this.zone).toLocalDate());
      if (day != null && row.getAmount() != null) {
        day[0] += row.getAmount();
        day[1]++;
      }
    }
    final List<PaymentStats.Day> daily = new ArrayList<>(byDay.size());
    byDay.forEach((date, day) -> daily.add(new PaymentStats.Day(date, day[0], (long) day[1])));
    return new PaymentStats(daily);
  }
}
