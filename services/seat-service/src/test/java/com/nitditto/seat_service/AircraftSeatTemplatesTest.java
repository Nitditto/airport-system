package com.nitditto.seat_service;

import static org.assertj.core.api.Assertions.assertThat;

import com.nitditto.enums.CabinClassType;
import com.nitditto.service.AircraftSeatTemplates;
import com.nitditto.service.AircraftSeatTemplates.AircraftSeatTemplate;
import com.nitditto.service.AircraftSeatTemplates.CabinSpec;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Mẫu máy bay: tổng ghế mỗi khoang phải bằng số ghế khai và khớp số công bố của hãng. */
class AircraftSeatTemplatesTest {

  private static CabinSpec cabin(final String code, final CabinClassType type) {
    final AircraftSeatTemplate template = AircraftSeatTemplates.find(code).orElseThrow();
    return template.cabins().stream().filter(c -> c.type() == type).findFirst().orElseThrow();
  }

  @Test
  void everyCabinFillsExactlyTheDeclaredSeatCount() {
    for (final AircraftSeatTemplate template : AircraftSeatTemplates.ALL) {
      for (final CabinSpec spec : template.cabins()) {
        final int filled = spec.rows().values().stream().mapToInt(String::length).sum();
        assertThat(filled).as(template.code() + " " + spec.type()).isEqualTo(spec.seats());
      }
    }
  }

  @Test
  void templateCodesAreUniqueAndCabinsDoNotShareRows() {
    final Set<String> codes = new HashSet<>();
    for (final AircraftSeatTemplate template : AircraftSeatTemplates.ALL) {
      assertThat(codes.add(template.code())).as("duplicate code " + template.code()).isTrue();
      // Số hàng liên tục giữa các khoang: không có hàng nào thuộc hai khoang.
      final Set<Integer> rows = new HashSet<>();
      for (final CabinSpec spec : template.cabins()) {
        for (final Integer row : spec.rows().keySet()) {
          assertThat(rows.add(row)).as(template.code() + " row " + row).isTrue();
        }
      }
    }
  }

  @Test
  void totalsMatchPublishedConfigurations() {
    final Map<String, Integer> expected = Map.of(
        "A320-200", 180, "A320NEO", 186, "A321", 185, "A321-200", 178, "A321NEO", 203,
        "A350-900", 305, "ATR72-500", 72, "B787-10", 367, "B787-9", 274);

    expected.forEach((code, total) ->
        assertThat(AircraftSeatTemplates.find(code).orElseThrow().totalSeats()).as(code).isEqualTo(total));
  }

  @Test
  void a350MatchesTheSeatMapShape() {
    final Map<Integer, String> business = cabin("A350-900", CabinClassType.BUSINESS).rows();
    final Map<Integer, String> premium = cabin("A350-900", CabinClassType.PREMIUM_ECONOMY).rows();
    final CabinSpec economySpec = cabin("A350-900", CabinClassType.ECONOMY);
    final Map<Integer, String> economy = economySpec.rows();

    assertThat(business).hasSize(8);
    assertThat(business.get(7)).isEqualTo("ABCD");
    // Hàng cuối thương gia chỉ còn ghế A (29 = 7 x 4 + 1).
    assertThat(business.get(8)).isEqualTo("A");
    assertThat(premium.keySet()).containsExactly(10, 11, 12, 14, 15);
    assertThat(economy.get(28)).isEqualTo("ABCGHI");
    assertThat(economySpec.isExitRow(28)).isTrue();
    assertThat(economySpec.hasExtraLegroom(28, 'A')).isTrue();
    assertThat(economySpec.hasExtraLegroom(30, 'A')).isFalse();
  }

  @Test
  void partialLastRowKeepsTheFirstLetters() {
    // A321 phổ thông 169 ghế = 28 hàng đủ 6 ghế + 1 ghế A ở hàng cuối.
    final Map<Integer, String> economy = cabin("A321", CabinClassType.ECONOMY).rows();

    assertThat(economy).hasSize(29);
    assertThat(economy.get(32)).isEqualTo("ABCDEF");
    assertThat(economy.get(33)).isEqualTo("A");
  }
}
