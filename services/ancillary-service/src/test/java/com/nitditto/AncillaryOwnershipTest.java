package com.nitditto;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.client.FlightClient;
import com.nitditto.client.SeatClient;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Meal;
import com.nitditto.payload.request.FlightMealRequest;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.FlightMealRepository;
import com.nitditto.repository.MealRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.FlightMealServiceImpl;
import com.nitditto.service.impl.MealServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Owner hãng A không được sửa/xoá suất ăn của hãng B, hay gắn suất ăn vào chuyến của hãng B. */
@ExtendWith(MockitoExtension.class)
class AncillaryOwnershipTest {

  @Mock
  private MealRepository mealRepository;
  @Mock
  private FlightMealRepository flightMealRepository;
  @Mock
  private AirlineClient airlineClient;
  @Mock
  private FlightClient flightClient;
  @Mock
  private SeatClient seatClient;

  private MealServiceImpl mealService;
  private FlightMealServiceImpl flightMealService;

  private final UUID ownerId = UUID.randomUUID();
  private final UUID ownAirlineId = UUID.randomUUID();
  private final UUID foreignAirlineId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    final AirlineOwnershipGuard guard = new AirlineOwnershipGuard(this.airlineClient, this.flightClient, this.seatClient);
    this.mealService = new MealServiceImpl(this.mealRepository, this.airlineClient, guard, null);
    this.flightMealService = new FlightMealServiceImpl(this.flightMealRepository, this.mealRepository, guard);
    when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(
        ApiResponse.success(AirlineResponse.builder().id(this.ownAirlineId).status(AirlineStatus.ACTIVE).build()));
  }

  @Test
  void deleteMeal_ofAnotherAirline_isNotFound_andNothingDeleted() {
    final Meal foreign = this.meal(this.foreignAirlineId);
    when(this.mealRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));

    assertThatThrownBy(() -> this.mealService.deleteMealById(this.ownerId, foreign.getId()))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.mealRepository, never()).delete(any(Meal.class));
  }

  @Test
  void updateMealAvailability_ofAnotherAirline_isNotFound() {
    final Meal foreign = this.meal(this.foreignAirlineId);
    when(this.mealRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));

    assertThatThrownBy(() -> this.mealService.updateAvailability(this.ownerId, foreign.getId(), false))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.mealRepository, never()).saveAndFlush(any());
  }

  @Test
  void createFlightMeal_onAnotherAirlinesFlight_isNotFound() {
    final Meal own = this.meal(this.ownAirlineId);
    final UUID foreignFlightId = UUID.randomUUID();
    when(this.mealRepository.findById(own.getId())).thenReturn(Optional.of(own));
    when(this.flightClient.getFlightById(foreignFlightId)).thenReturn(ApiResponse.success(FlightResponse.builder()
        .id(foreignFlightId).airline(AirlineResponse.builder().id(this.foreignAirlineId).build()).build()));
    final FlightMealRequest request = FlightMealRequest.builder()
        .mealId(own.getId()).flightId(foreignFlightId).price(10.0).build();

    assertThatThrownBy(() -> this.flightMealService.createFlightMeal(this.ownerId, request))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.flightMealRepository, never()).save(any());
  }

  @Test
  void createFlightMeal_whenFlightAirlineUnknown_isRejected() {
    final Meal own = this.meal(this.ownAirlineId);
    final UUID flightId = UUID.randomUUID();
    when(this.mealRepository.findById(own.getId())).thenReturn(Optional.of(own));
    when(this.flightClient.getFlightById(flightId)).thenReturn(
        ApiResponse.success(FlightResponse.builder().id(flightId).build()));
    final FlightMealRequest request = FlightMealRequest.builder()
        .mealId(own.getId()).flightId(flightId).price(10.0).build();

    assertThatThrownBy(() -> this.flightMealService.createFlightMeal(this.ownerId, request))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.flightMealRepository, never()).save(any());
  }

  private Meal meal(final UUID airlineId) {
    final Meal meal = Meal.builder().airlineId(airlineId).build();
    meal.setId(UUID.randomUUID());
    return meal;
  }
}
