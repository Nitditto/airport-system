package com.nitditto.service.impl;

import com.nitditto.client.SeatClient;
import com.nitditto.enums.CabinClassType;
import com.nitditto.model.Ancillary;
import com.nitditto.model.FlightCabinAncillary;
import com.nitditto.model.FlightMeal;
import com.nitditto.model.Meal;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.payload.response.FlightExtrasDefaultsResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.AncillaryRepository;
import com.nitditto.repository.FlightCabinAncillaryRepository;
import com.nitditto.repository.FlightMealRepository;
import com.nitditto.repository.MealRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.FlightExtrasService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class FlightExtrasServiceImpl implements FlightExtrasService {

    private final MealRepository mealRepository;
    private final AncillaryRepository ancillaryRepository;
    private final FlightMealRepository flightMealRepository;
    private final FlightCabinAncillaryRepository flightCabinAncillaryRepository;
    private final AirlineOwnershipGuard ownershipGuard;
    private final SeatClient seatClient;

    @Override
    @Transactional
    public FlightExtrasDefaultsResponse applyDefaults(final UUID userId, final UUID flightId) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        final FlightResponse flight = this.ownershipGuard.requireFlightOwned(airlineId, flightId);

        final int meals = this.applyMeals(airlineId, flightId);
        final int ancillaries = this.applyAncillaries(airlineId, flight, flightId);
        log.info("Applied extras defaults flightId={} airlineId={} meals={} ancillaries={}",
                flightId, airlineId, meals, ancillaries);
        return new FlightExtrasDefaultsResponse(meals, ancillaries);
    }

    private int applyMeals(final UUID airlineId, final UUID flightId) {
        final Set<UUID> assigned = new HashSet<>();
        for (final FlightMeal existing : this.flightMealRepository.findByFlightId(flightId)) {
            assigned.add(existing.getMealId());
        }
        final List<FlightMeal> created = new ArrayList<>();
        for (final Meal meal : this.mealRepository.findByAirlineId(airlineId)) {
            if (!Boolean.TRUE.equals(meal.getAvailable()) || meal.getDefaultPrice() == null
                    || assigned.contains(meal.getId())) {
                continue;
            }
            created.add(FlightMeal.builder()
                    .flightId(flightId)
                    .mealId(meal.getId())
                    .price(meal.getDefaultPrice())
                    .displayOrder(meal.getDisplayOrder() != null ? meal.getDisplayOrder() : 0)
                    .build());
        }
        this.flightMealRepository.saveAll(created);
        return created.size();
    }

    // Mỗi dịch vụ được gắn cho từng hạng ghế của máy bay; hạng từ includedFromCabin trở lên được tặng kèm (giá 0).
    private int applyAncillaries(final UUID airlineId, final FlightResponse flight, final UUID flightId) {
        if (flight.getAircraft() == null) {
            return 0;
        }
        final List<CabinClassResponse> cabins =
                this.seatClient.getCabinClassesByAircraftId(flight.getAircraft().getId()).getData();
        if (cabins == null || cabins.isEmpty()) {
            return 0;
        }
        final Set<String> assigned = new HashSet<>();
        for (final FlightCabinAncillary existing : this.flightCabinAncillaryRepository.findByFlightId(flightId)) {
            assigned.add(key(existing.getCabinClassId(), existing.getAncillaryId()));
        }
        final List<FlightCabinAncillary> created = new ArrayList<>();
        for (final Ancillary ancillary : this.ancillaryRepository.findByAirlineId(airlineId)) {
            if (ancillary.getDefaultPrice() == null && ancillary.getIncludedFromCabin() == null) {
                continue;
            }
            for (final CabinClassResponse cabin : cabins) {
                if (Boolean.FALSE.equals(cabin.getIsBookable())
                        || assigned.contains(key(cabin.getId(), ancillary.getId()))) {
                    continue;
                }
                final boolean included = isIncluded(ancillary.getIncludedFromCabin(), cabin.getName());
                if (!included && ancillary.getDefaultPrice() == null) {
                    continue;
                }
                created.add(FlightCabinAncillary.builder()
                        .flightId(flightId)
                        .cabinClassId(cabin.getId())
                        .ancillaryId(ancillary.getId())
                        .includedInFare(included)
                        .price(included ? 0.0 : ancillary.getDefaultPrice())
                        .build());
            }
        }
        this.flightCabinAncillaryRepository.saveAll(created);
        return created.size();
    }

    // Thứ tự enum là thứ tự hạng: ECONOMY < PREMIUM_ECONOMY < BUSINESS < FIRST.
    static boolean isIncluded(final CabinClassType includedFrom, final String cabinName) {
        if (includedFrom == null || cabinName == null) {
            return false;
        }
        try {
            return CabinClassType.valueOf(cabinName).ordinal() >= includedFrom.ordinal();
        } catch (final IllegalArgumentException ex) {
            return false;
        }
    }

    private static String key(final UUID cabinClassId, final UUID ancillaryId) {
        return cabinClassId + ":" + ancillaryId;
    }
}
