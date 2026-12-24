package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.payload.response.BookingStatsResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.impl.BookingStatsServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BookingStatsServiceImplTest {

  // 2026-12-24 10:00 giờ Việt Nam.
  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T03:00:00Z"), ZoneOffset.UTC);

  @Mock
  private BookingRepository bookingRepository;

  private static BookingRepository.CreatedStatus row(final String createdAt, final BookingStatus status) {
    return new BookingRepository.CreatedStatus() {
      @Override
      public Instant getCreatedAt() {
        return Instant.parse(createdAt);
      }

      @Override
      public BookingStatus getBookingStatus() {
        return status;
      }
    };
  }

  private static BookingRepository.StatusCount count(final BookingStatus status, final long total) {
    return new BookingRepository.StatusCount() {
      @Override
      public BookingStatus getStatus() {
        return status;
      }

      @Override
      public long getTotal() {
        return total;
      }
    };
  }

  @Test
  void bucketsByVietnamDayAndFillsEmptyDays() {
    final BookingStatsServiceImpl service = new BookingStatsServiceImpl(this.bookingRepository, CLOCK,
        "Asia/Ho_Chi_Minh");
    when(this.bookingRepository.findByCreatedAtGreaterThanEqual(Instant.parse("2026-12-21T17:00:00Z")))
        .thenReturn(List.of(
            // 23:30 UTC ngày 22 = 06:30 ngày 23 giờ Việt Nam.
            row("2026-12-22T23:30:00Z", BookingStatus.CONFIRMED),
            row("2026-12-23T17:30:00Z", BookingStatus.CANCELLED),
            row("2026-12-24T02:00:00Z", BookingStatus.CONFIRMED)));
    when(this.bookingRepository.countGroupByStatus())
        .thenReturn(List.of(count(BookingStatus.CONFIRMED, 7), count(BookingStatus.CANCELLED, 2)));

    final BookingStatsResponse stats = service.stats(3);

    assertThat(stats.daily()).extracting(BookingStatsResponse.Day::date)
        .containsExactly(LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 24));
    assertThat(stats.daily().get(0).created().values()).allMatch(value -> value == 0L);
    assertThat(stats.daily().get(1).created()).containsEntry(BookingStatus.CONFIRMED, 1L);
    assertThat(stats.daily().get(2).created()).containsEntry(BookingStatus.CONFIRMED, 1L)
        .containsEntry(BookingStatus.CANCELLED, 1L);
    assertThat(stats.byStatus()).containsEntry(BookingStatus.CONFIRMED, 7L).containsEntry(BookingStatus.PENDING, 0L);
  }

  @Test
  void rejectsWindowOutsideOneToNinetyDays() {
    final BookingStatsServiceImpl service = new BookingStatsServiceImpl(this.bookingRepository, CLOCK,
        "Asia/Ho_Chi_Minh");
    assertThatThrownBy(() -> service.stats(0)).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> service.stats(91)).isInstanceOf(BusinessException.class);
  }
}
