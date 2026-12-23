package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.FlightClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.AncillaryType;
import com.nitditto.enums.CabinClassType;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Ancillary;
import com.nitditto.model.FlightCabinAncillary;
import com.nitditto.model.FlightMeal;
import com.nitditto.model.Meal;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.payload.response.FlightExtrasDefaultsResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.AncillaryRepository;
import com.nitditto.repository.FlightCabinAncillaryRepository;
import com.nitditto.repository.FlightMealRepository;
import com.nitditto.repository.MealRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.FlightExtrasServiceImpl;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FlightExtrasDefaultsTest {

    @Mock private MealRepository mealRepository;
    @Mock private AncillaryRepository ancillaryRepository;
    @Mock private FlightMealRepository flightMealRepository;
    @Mock private FlightCabinAncillaryRepository flightCabinAncillaryRepository;
    @Mock private AirlineClient airlineClient;
    @Mock private FlightClient flightClient;
    @Mock private SeatClient seatClient;

    private FlightExtrasServiceImpl service;

    private final UUID ownerId = UUID.randomUUID();
    private final UUID airlineId = UUID.randomUUID();
    private final UUID flightId = UUID.randomUUID();
    private final UUID aircraftId = UUID.randomUUID();
    private final CabinClassResponse economy = this.cabin("ECONOMY");
    private final CabinClassResponse business = this.cabin("BUSINESS");
    private final CabinClassResponse first = this.cabin("FIRST");

    @BeforeEach
    void setUp() {
        final AirlineOwnershipGuard guard = new AirlineOwnershipGuard(this.airlineClient, this.flightClient, this.seatClient);
        this.service = new FlightExtrasServiceImpl(this.mealRepository, this.ancillaryRepository,
                this.flightMealRepository, this.flightCabinAncillaryRepository, guard, this.seatClient);
        when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(
                ApiResponse.success(AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
        lenient().when(this.flightClient.getFlightById(this.flightId)).thenReturn(ApiResponse.success(FlightResponse.builder()
                .id(this.flightId)
                .airline(AirlineResponse.builder().id(this.airlineId).build())
                .aircraft(AircraftResponse.builder().id(this.aircraftId).build())
                .build()));
    }

    @Test
    void mealsWithDefaultPrice_areAttached_skippingAssignedUnavailableAndUnpriced() {
        final Meal fresh = this.meal(120000.0, true);
        final Meal assigned = this.meal(90000.0, true);
        final Meal unpriced = this.meal(null, true);
        final Meal off = this.meal(50000.0, false);
        when(this.mealRepository.findByAirlineId(this.airlineId)).thenReturn(List.of(fresh, assigned, unpriced, off));
        when(this.flightMealRepository.findByFlightId(this.flightId)).thenReturn(
                List.of(FlightMeal.builder().flightId(this.flightId).mealId(assigned.getId()).build()));
        this.noCabins();

        final FlightExtrasDefaultsResponse result = this.service.applyDefaults(this.ownerId, this.flightId);

        assertThat(result.meals()).isEqualTo(1);
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<FlightMeal>> saved = ArgumentCaptor.forClass(List.class);
        verify(this.flightMealRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).singleElement().satisfies(fm -> {
            assertThat(fm.getMealId()).isEqualTo(fresh.getId());
            assertThat(fm.getPrice()).isEqualTo(120000.0);
        });
    }

    @Test
    void ancillary_isIncludedFromBusinessUp_andPricedBelow() {
        final Ancillary lounge = this.ancillary(300000.0, CabinClassType.BUSINESS);
        when(this.mealRepository.findByAirlineId(this.airlineId)).thenReturn(List.of());
        when(this.flightMealRepository.findByFlightId(this.flightId)).thenReturn(List.of());
        when(this.ancillaryRepository.findByAirlineId(this.airlineId)).thenReturn(List.of(lounge));
        when(this.flightCabinAncillaryRepository.findByFlightId(this.flightId)).thenReturn(List.of());
        when(this.seatClient.getCabinClassesByAircraftId(this.aircraftId))
                .thenReturn(ApiResponse.success(List.of(this.economy, this.business, this.first)));

        final FlightExtrasDefaultsResponse result = this.service.applyDefaults(this.ownerId, this.flightId);

        assertThat(result.ancillaries()).isEqualTo(3);
        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<FlightCabinAncillary>> saved = ArgumentCaptor.forClass(List.class);
        verify(this.flightCabinAncillaryRepository).saveAll(saved.capture());
        final List<FlightCabinAncillary> rows = saved.getValue();
        assertThat(this.row(rows, this.economy).getIncludedInFare()).isFalse();
        assertThat(this.row(rows, this.economy).getPrice()).isEqualTo(300000.0);
        assertThat(this.row(rows, this.business).getIncludedInFare()).isTrue();
        assertThat(this.row(rows, this.business).getPrice()).isEqualTo(0.0);
        assertThat(this.row(rows, this.first).getIncludedInFare()).isTrue();
    }

    @Test
    void ancillaryWithoutPriceAndNotIncluded_isSkippedForThatCabin_andExistingRowsKept() {
        // Không có giá mặc định, chỉ tặng từ FIRST: Economy/Business không có dòng nào; Business đã có sẵn vẫn không đụng.
        final Ancillary onlyFirst = this.ancillary(null, CabinClassType.FIRST);
        when(this.mealRepository.findByAirlineId(this.airlineId)).thenReturn(List.of());
        when(this.flightMealRepository.findByFlightId(this.flightId)).thenReturn(List.of());
        when(this.ancillaryRepository.findByAirlineId(this.airlineId)).thenReturn(List.of(onlyFirst));
        when(this.flightCabinAncillaryRepository.findByFlightId(this.flightId)).thenReturn(List.of(
                FlightCabinAncillary.builder().flightId(this.flightId).cabinClassId(this.first.getId())
                        .ancillaryId(onlyFirst.getId()).build()));
        when(this.seatClient.getCabinClassesByAircraftId(this.aircraftId))
                .thenReturn(ApiResponse.success(List.of(this.economy, this.business, this.first)));

        final FlightExtrasDefaultsResponse result = this.service.applyDefaults(this.ownerId, this.flightId);

        assertThat(result.ancillaries()).isZero();
    }

    @Test
    void flightOfAnotherAirline_isNotFound_andNothingSaved() {
        final UUID foreignFlight = UUID.randomUUID();
        when(this.flightClient.getFlightById(foreignFlight)).thenReturn(ApiResponse.success(FlightResponse.builder()
                .id(foreignFlight).airline(AirlineResponse.builder().id(UUID.randomUUID()).build()).build()));

        assertThatThrownBy(() -> this.service.applyDefaults(this.ownerId, foreignFlight))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(this.flightMealRepository, never()).saveAll(any());
        verify(this.flightCabinAncillaryRepository, never()).saveAll(any());
    }

    private void noCabins() {
        when(this.seatClient.getCabinClassesByAircraftId(this.aircraftId)).thenReturn(ApiResponse.success(List.of()));
    }

    private FlightCabinAncillary row(final List<FlightCabinAncillary> rows, final CabinClassResponse cabin) {
        return rows.stream().filter(r -> r.getCabinClassId().equals(cabin.getId())).findFirst().orElseThrow();
    }

    private CabinClassResponse cabin(final String name) {
        return CabinClassResponse.builder().id(UUID.randomUUID()).name(name).isBookable(true).build();
    }

    private Meal meal(final Double defaultPrice, final boolean available) {
        final Meal meal = Meal.builder().code("M").airlineId(this.airlineId).available(available)
                .defaultPrice(defaultPrice).build();
        meal.setId(UUID.randomUUID());
        return meal;
    }

    private Ancillary ancillary(final Double defaultPrice, final CabinClassType includedFrom) {
        final Ancillary ancillary = Ancillary.builder().type(AncillaryType.values()[0]).name("Lounge")
                .airlineId(this.airlineId).defaultPrice(defaultPrice).includedFromCabin(includedFrom).build();
        ancillary.setId(UUID.randomUUID());
        return ancillary;
    }
}
