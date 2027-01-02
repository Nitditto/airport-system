package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.nitditto.model.FlightCabinAncillary;
import com.nitditto.model.FlightMeal;
import com.nitditto.repository.FlightCabinAncillaryRepository;
import com.nitditto.repository.FlightMealRepository;
import com.nitditto.service.impl.FlightCabinAncillaryServiceImpl;
import com.nitditto.service.impl.FlightMealServiceImpl;
import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Nhiều khách cùng chọn một món thì id lặp lại trong danh sách: phải tính đủ từng suất. */
class ExtraPriceTest {

  private final UUID rice = UUID.randomUUID();
  private final UUID noodles = UUID.randomUUID();

  @Test
  void mealPrice_countsEveryOccurrence() {
    final FlightMealRepository repository = mock(FlightMealRepository.class);
    final FlightMeal a = FlightMeal.builder().price(90_000.0).build();
    a.setId(this.rice);
    final FlightMeal b = FlightMeal.builder().price(70_000.0).build();
    b.setId(this.noodles);
    when(repository.findAllById(anyList())).thenReturn(List.of(a, b));

    final double total = create(FlightMealServiceImpl.class, repository)
        .calculateMealPrice(List.of(this.rice, this.noodles, this.rice));

    assertThat(total).isEqualTo(250_000.0);
  }

  @Test
  void ancillaryPrice_countsEveryOccurrence() {
    final FlightCabinAncillaryRepository repository = mock(FlightCabinAncillaryRepository.class);
    final FlightCabinAncillary bag = FlightCabinAncillary.builder().price(200_000.0).build();
    bag.setId(this.rice);
    when(repository.findAllById(anyList())).thenReturn(List.of(bag));

    final double total = create(FlightCabinAncillaryServiceImpl.class, repository)
        .calculateAncillaryPrice(List.of(this.rice, this.rice, this.rice));

    assertThat(total).isEqualTo(600_000.0);
  }

  // Hàm tính giá chỉ đụng repository; các dependency còn lại để null.
  private static <T> T create(final Class<T> type, final Object repository) {
    final Constructor<?> constructor = type.getDeclaredConstructors()[0];
    final Object[] args = Arrays.stream(constructor.getParameterTypes())
        .map(p -> p.isInstance(repository) ? repository : null).toArray();
    try {
      return type.cast(constructor.newInstance(args));
    } catch (final ReflectiveOperationException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
