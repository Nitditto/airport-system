package com.nitditto.service.impl;

import com.nitditto.client.FlightClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.CabinClassType;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.FlightCabinAncillary;
import com.nitditto.model.FlightMeal;
import com.nitditto.payload.request.FlightCopyRequest;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.payload.response.FlightExtrasCopyResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.FlightCabinAncillaryRepository;
import com.nitditto.repository.FlightMealRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.FlightExtrasCopyService;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightExtrasCopyServiceImpl implements FlightExtrasCopyService {

    private final FlightMealRepository flightMealRepository;
    private final FlightCabinAncillaryRepository flightCabinAncillaryRepository;
    private final AirlineOwnershipGuard ownershipGuard;
    private final FlightClient flightClient;
    private final SeatClient seatClient;

    @Override
    @Transactional
    public FlightExtrasCopyResponse copyExtras(final UUID userId, final FlightCopyRequest request) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        final FlightResponse source = this.ownershipGuard.requireFlightOwned(airlineId, request.sourceFlightId());
        final List<FlightMeal> sourceMeals = this.flightMealRepository.findByFlightId(request.sourceFlightId());
        final List<FlightCabinAncillary> sourceAncillaries =
                this.flightCabinAncillaryRepository.findByFlightId(request.sourceFlightId());
        if (sourceMeals.isEmpty() && sourceAncillaries.isEmpty()) {
            throw new BusinessException("Source flight has no meals or services to copy");
        }
        final List<UUID> targetIds = request.targetFlightIds().stream().distinct()
                .filter(id -> !id.equals(request.sourceFlightId())).toList();
        if (targetIds.isEmpty()) {
            throw new BusinessException("Choose at least one flight other than the source");
        }
        final Map<UUID, FlightResponse> targets = this.ownedTargets(airlineId, targetIds);

        final int[] skipped = {0};
        final List<FlightMeal> meals = this.copyMeals(sourceMeals, targetIds, skipped);
        final List<FlightCabinAncillary> ancillaries =
                this.copyAncillaries(source, sourceAncillaries, targets, targetIds, skipped);
        this.flightMealRepository.saveAll(meals);
        this.flightCabinAncillaryRepository.saveAll(ancillaries);
        log.info("Copied extras from flightId={} to {} flights meals={} ancillaries={} skipped={}", request.sourceFlightId(),
                targetIds.size(), meals.size(), ancillaries.size(), skipped[0]);
        return new FlightExtrasCopyResponse(meals.size(), ancillaries.size(), skipped[0]);
    }

    // Chuyến của hãng khác hoặc không tồn tại trả 404 như mọi thao tác khác, không bỏ qua âm thầm.
    private Map<UUID, FlightResponse> ownedTargets(final UUID airlineId, final List<UUID> targetIds) {
        final Map<UUID, FlightResponse> targets = this.flightClient.getFlightsByIds(targetIds).getData();
        for (final UUID id : targetIds) {
            final FlightResponse flight = targets == null ? null : targets.get(id);
            if (flight == null || flight.getAirline() == null || !airlineId.equals(flight.getAirline().getId())) {
                throw new ResourceNotFoundException("Flight", "id", id);
            }
        }
        return targets;
    }

    private List<FlightMeal> copyMeals(final List<FlightMeal> sourceMeals, final List<UUID> targetIds,
            final int[] skipped) {
        if (sourceMeals.isEmpty()) {
            return List.of();
        }
        final Set<String> taken = new HashSet<>();
        for (final FlightMeal existing : this.flightMealRepository.findByFlightIdIn(targetIds)) {
            taken.add(existing.getFlightId() + "|" + existing.getMealId());
        }
        final List<FlightMeal> copies = new ArrayList<>();
        for (final UUID targetId : targetIds) {
            for (final FlightMeal meal : sourceMeals) {
                if (!taken.add(targetId + "|" + meal.getMealId())) {
                    skipped[0]++;
                    continue;
                }
                copies.add(FlightMeal.builder().flightId(targetId).mealId(meal.getMealId())
                        .available(meal.getAvailable()).price(meal.getPrice())
                        .displayOrder(meal.getDisplayOrder()).build());
            }
        }
        return copies;
    }

    // Dịch vụ gắn theo hạng ghế: ghép hạng của máy bay đích theo loại (ECONOMY, BUSINESS...) của hạng nguồn.
    private List<FlightCabinAncillary> copyAncillaries(final FlightResponse source,
            final List<FlightCabinAncillary> sourceAncillaries, final Map<UUID, FlightResponse> targets,
            final List<UUID> targetIds, final int[] skipped) {
        if (sourceAncillaries.isEmpty()) {
            return List.of();
        }
        final Map<UUID, CabinClassType> sourceTypeByCabinId = new HashMap<>();
        if (source.getAircraft() != null) {
            for (final CabinClassResponse cabin
                    : this.seatClient.getCabinClassesByAircraftId(source.getAircraft().getId()).getData()) {
                final CabinClassType type = typeOf(cabin.getName());
                if (type != null) {
                    sourceTypeByCabinId.put(cabin.getId(), type);
                }
            }
        }
        final List<UUID> aircraftIds = targets.values().stream().filter(flight -> flight.getAircraft() != null)
                .map(flight -> flight.getAircraft().getId()).distinct().toList();
        // Một lời gọi cho mỗi loại hạng của chuyến nguồn (tối đa số giá trị enum), không theo số chuyến đích.
        final Map<CabinClassType, Map<UUID, CabinClassResponse>> cabinsByType = new EnumMap<>(CabinClassType.class);
        for (final CabinClassType type : new HashSet<>(sourceTypeByCabinId.values())) {
            cabinsByType.put(type, aircraftIds.isEmpty() ? Map.of()
                    : this.seatClient.getBookableByAircraftIds(type, aircraftIds).getData());
        }
        final Set<String> taken = new HashSet<>();
        for (final FlightCabinAncillary existing : this.flightCabinAncillaryRepository.findByFlightIdIn(targetIds)) {
            taken.add(existing.getFlightId() + "|" + existing.getCabinClassId() + "|" + existing.getAncillaryId());
        }
        final List<FlightCabinAncillary> copies = new ArrayList<>();
        for (final UUID targetId : targetIds) {
            final FlightResponse target = targets.get(targetId);
            final UUID aircraftId = target.getAircraft() != null ? target.getAircraft().getId() : null;
            for (final FlightCabinAncillary item : sourceAncillaries) {
                final CabinClassType type = sourceTypeByCabinId.get(item.getCabinClassId());
                final CabinClassResponse cabin = type == null || aircraftId == null ? null
                        : cabinsByType.getOrDefault(type, Map.of()).get(aircraftId);
                if (cabin == null || !taken.add(targetId + "|" + cabin.getId() + "|" + item.getAncillaryId())) {
                    skipped[0]++;
                    continue;
                }
                copies.add(FlightCabinAncillary.builder().flightId(targetId).cabinClassId(cabin.getId())
                        .ancillaryId(item.getAncillaryId()).available(item.getAvailable())
                        .maxQuantity(item.getMaxQuantity()).price(item.getPrice())
                        .includedInFare(item.getIncludedInFare()).build());
            }
        }
        return copies;
    }

    private static CabinClassType typeOf(final String name) {
        try {
            return name == null ? null : CabinClassType.valueOf(name);
        } catch (final IllegalArgumentException ex) {
            return null;
        }
    }
}
