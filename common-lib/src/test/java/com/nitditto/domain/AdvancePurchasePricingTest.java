package com.nitditto.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.nitditto.payload.response.FareResponse;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AdvancePurchasePricingTest {

  private static final Instant NOW = Instant.parse("2027-01-01T00:00:00Z");

  private static FareResponse fare() {
    return FareResponse.builder().baseFare(1_000_000.0).totalPrice(1_250_000.0).build();
  }

  private static double priceAt(final long days) {
    return AdvancePurchasePricing.applyTo(fare(), NOW.plus(Duration.ofDays(days)), NOW).getTotalPrice();
  }

  @Test
  void earlierBookingIsCheaper_andOnlyBaseFareScales() {
    assertEquals(1_000_000.0, priceAt(90));
    assertEquals(1_100_000.0, priceAt(45));
    assertEquals(1_200_000.0, priceAt(20));
    assertEquals(1_250_000.0, priceAt(10));
    assertEquals(1_400_000.0, priceAt(5));
    assertEquals(1_550_000.0, priceAt(1));
  }

  @Test
  void tierBoundaryCountsWholeDays() {
    assertEquals(1_100_000.0, priceAt(30));
    assertEquals(1_200_000.0, AdvancePurchasePricing.applyTo(fare(),
        NOW.plus(Duration.ofDays(30)).minusSeconds(1), NOW).getTotalPrice());
  }

  @Test
  void leavesFareUntouchedWhenNothingToScale() {
    final FareResponse noBase = FareResponse.builder().totalPrice(500_000.0).build();
    assertSame(noBase, AdvancePurchasePricing.applyTo(noBase, NOW.plus(Duration.ofDays(90)), NOW));
    final FareResponse regular = fare();
    assertSame(regular, AdvancePurchasePricing.applyTo(regular, NOW.plus(Duration.ofDays(10)), NOW));
    assertSame(regular, AdvancePurchasePricing.applyTo(regular, null, NOW));
  }
}
