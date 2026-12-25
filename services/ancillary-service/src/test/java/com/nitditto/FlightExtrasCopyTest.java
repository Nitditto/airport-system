package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.FlightClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.AirlineStatus;
import com.nitditto.enums.CabinClassType;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.FlightCabinAncillary;
import com.nitditto.model.FlightMeal;
import com.nitditto.payload.request.FlightCopyRequest;
import com.nitditto.payload.response.AircraftResponse;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.payload.response.FlightExtrasCopyResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.FlightCabinAncillaryRepository;
import com.nitditto.repository.FlightMealRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.FlightExtrasCopyServiceImpl;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FlightExtrasCopyTest {

    @Mock private FlightMealRepository flightMealRepository;
    @Mock private FlightCabinAncillaryRepository flightCabinAncillaryRepository;
    @Mock private AirlineClient airlineClient;
    @Mock private FlightClient flightClient;
    @Mock private SeatClient seatClient;
    @Captor private ArgumentCaptor<List<FlightMeal>> mealsCaptor;
    @Captor private ArgumentCaptor<List<FlightCabinAncillary>> ancillariesCaptor;

    private FlightExtrasCopyServiceImpl service;

    private final UUID ownerId = UUID.randomUUID();
    private final UUID airlineId = UUID.randomUUID();
    private final UUID sourceId = UUID.randomUUID();
    private final UUID targetId = UUID.randomUUID();
    private final UUID sourceAircraft = UUID.randomUUID();
    private final UUID targetAircraft = UUID.randomUUID();
    private final UUID sourceEconomy = UUID.randomUUID();
    private final UUID sourceBusiness = UUID.randomUUID();
    private final UUID targetEconomy = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        final AirlineOwnershipGuard guard = new AirlineOwnershipGuard(this.airlineClient, this.flightClient, this.seatClient);
        this.service = new FlightExtrasCopyServiceImpl(this.flightMealRepository, this.flightCabinAncillaryRepository,
                guard, this.flightClient, this.seatClient);
        when(this.airlineClient.getAirlineByOwner(this.ownerId)).thenReturn(
                ApiResponse.success(AirlineResponse.builder().id(this.airlineId).status(AirlineStatus.ACTIVE).build()));
        when(this.flightClient.getFlightById(this.sourceId)).thenReturn(
                ApiResponse.success(this.flight(this.sourceId, this.airlineId, this.sourceAircraft)));
    }

    @Test
    void copyExtras_keepsPrices_matchesCabinByType_andSkipsWhatTheTargetHasOrLacks() {
        final UUID mealA = UUID.randomUUID();
        final UUID mealB = UUID.randomUUID();
        final UUID wifi = UUID.randomUUID();
        when(this.flightMealRepository.findByFlightId(this.sourceId)).thenReturn(List.of(
                FlightMeal.builder().flightId(this.sourceId).mealId(mealA).price(95_000.0).displayOrder(1).build(),
                FlightMeal.builder().flightId(this.sourceId).mealId(mealB).price(120_000.0).displayOrder(2).build()));
        when(this.flightCabinAncillaryRepository.findByFlightId(this.sourceId)).thenReturn(List.of(
                FlightCabinAncillary.builder().cabinClassId(this.sourceEconomy).ancillaryId(wifi).price(150_000.0).build(),
                FlightCabinAncillary.builder().cabinClassId(this.sourceBusiness).ancillaryId(wifi).price(0.0)
                        .includedInFare(true).build()));
        when(this.flightClient.getFlightsByIds(List.of(this.targetId))).thenReturn(ApiResponse.success(
                Map.of(this.targetId, this.flight(this.targetId, this.airlineId, this.targetAircraft))));
        when(this.seatClient.getCabinClassesByAircraftId(this.sourceAircraft)).thenReturn(ApiResponse.success(List.of(
                this.cabin(this.sourceEconomy, "ECONOMY"), this.cabin(this.sourceBusiness, "BUSINESS"))));
        when(this.seatClient.getBookableByAircraftIds(eq(CabinClassType.ECONOMY), anyList())).thenReturn(
                ApiResponse.success(Map.of(this.targetAircraft, this.cabin(this.targetEconomy, "ECONOMY"))));
        when(this.seatClient.getBookableByAircraftIds(eq(CabinClassType.BUSINESS), anyList()))
                .thenReturn(ApiResponse.success(Map.of()));
        // Chuyến đích đã có món A với giá riêng: không ghi đè.
        when(this.flightMealRepository.findByFlightIdIn(List.of(this.targetId))).thenReturn(List.of(
                FlightMeal.builder().flightId(this.targetId).mealId(mealA).price(80_000.0).build()));
        when(this.flightCabinAncillaryRepository.findByFlightIdIn(List.of(this.targetId))).thenReturn(List.of());

        final FlightExtrasCopyResponse response = this.service.copyExtras(this.ownerId,
                new FlightCopyRequest(this.sourceId, List.of(this.targetId)));

        assertThat(response).isEqualTo(new FlightExtrasCopyResponse(1, 1, 2));
        verify(this.flightMealRepository).saveAll(this.mealsCaptor.capture());
        assertThat(this.mealsCaptor.getValue()).singleElement().satisfies(meal -> {
            assertThat(meal.getFlightId()).isEqualTo(this.targetId);
            assertThat(meal.getMealId()).isEqualTo(mealB);
            assertThat(meal.getPrice()).isEqualTo(120_000.0);
        });
        verify(this.flightCabinAncillaryRepository).saveAll(this.ancillariesCaptor.capture());
        assertThat(this.ancillariesCaptor.getValue()).singleElement().satisfies(item -> {
            assertThat(item.getCabinClassId()).isEqualTo(this.targetEconomy);
            assertThat(item.getPrice()).isEqualTo(150_000.0);
        });
    }

    @Test
    void copyExtras_toAnotherAirlinesFlight_isNotFound_andSavesNothing() {
        when(this.flightMealRepository.findByFlightId(this.sourceId)).thenReturn(List.of(
                FlightMeal.builder().flightId(this.sourceId).mealId(UUID.randomUUID()).price(95_000.0).build()));
        when(this.flightCabinAncillaryRepository.findByFlightId(this.sourceId)).thenReturn(List.of());
        when(this.flightClient.getFlightsByIds(List.of(this.targetId))).thenReturn(ApiResponse.success(
                Map.of(this.targetId, this.flight(this.targetId, UUID.randomUUID(), this.targetAircraft))));

        assertThatThrownBy(() -> this.service.copyExtras(this.ownerId,
                new FlightCopyRequest(this.sourceId, List.of(this.targetId))))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(this.flightMealRepository, never()).saveAll(any());
    }

    private FlightResponse flight(final UUID id, final UUID airline, final UUID aircraft) {
        return FlightResponse.builder().id(id).airline(AirlineResponse.builder().id(airline).build())
                .aircraft(AircraftResponse.builder().id(aircraft).build()).build();
    }

    private CabinClassResponse cabin(final UUID id, final String name) {
        return CabinClassResponse.builder().id(id).name(name).build();
    }
}
