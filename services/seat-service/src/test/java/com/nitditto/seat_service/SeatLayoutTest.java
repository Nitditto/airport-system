package com.nitditto.seat_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nitditto.enums.SeatType;
import com.nitditto.exception.BusinessException;
import com.nitditto.service.SeatLayout;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Bố cục ghế: chữ cột đánh liên tiếp từ A, trái sang phải, loại ghế theo lối đi. */
class SeatLayoutTest {

  private static List<SeatType> typesOf(final SeatLayout layout) {
    return layout.letters().chars().mapToObj(c -> layout.typeOf((char) c)).toList();
  }

  @Test
  void threeThreeThreeLettersRunFromAAcrossAisles() {
    final SeatLayout layout = SeatLayout.parse("3-3-3");

    assertThat(layout.letters()).isEqualTo("ABCDEFGHI");
    assertThat(layout.groups()).containsExactly("ABC", "DEF", "GHI");
    assertThat(typesOf(layout)).containsExactly(
        SeatType.WINDOW, SeatType.MIDDLE, SeatType.AISLE,
        SeatType.AISLE, SeatType.MIDDLE, SeatType.AISLE,
        SeatType.AISLE, SeatType.MIDDLE, SeatType.WINDOW);
  }

  @Test
  void oneTwoOneHasNoMiddleSeat() {
    final SeatLayout layout = SeatLayout.parse("1-2-1");

    assertThat(layout.letters()).isEqualTo("ABCD");
    assertThat(typesOf(layout)).containsExactly(
        SeatType.WINDOW, SeatType.AISLE, SeatType.AISLE, SeatType.WINDOW);
  }

  @Test
  void legacySidesGiveSameTypesAsTheOldRule() {
    final SeatLayout layout = SeatLayout.ofSides(3, 3);

    assertThat(layout.letters()).isEqualTo("ABCDEF");
    assertThat(typesOf(layout)).containsExactly(
        SeatType.WINDOW, SeatType.MIDDLE, SeatType.AISLE, SeatType.AISLE, SeatType.MIDDLE, SeatType.WINDOW);
    assertThat(layout.asText()).isEqualTo("3-3");
  }

  @Test
  void rejectsMalformedOrTooWideLayouts() {
    assertThatThrownBy(() -> SeatLayout.parse("ABC-DEF")).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> SeatLayout.parse("3--3")).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> SeatLayout.parse("0-3")).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> SeatLayout.parse("5-5-5")).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> SeatLayout.parse(null)).isInstanceOf(BusinessException.class);
  }
}
