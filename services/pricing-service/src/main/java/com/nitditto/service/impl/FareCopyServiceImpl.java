package com.nitditto.service.impl;

import com.nitditto.client.FlightClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.CabinClassType;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.BaggagePolicy;
import com.nitditto.model.Fare;
import com.nitditto.model.FareRules;
import com.nitditto.payload.request.FlightCopyRequest;
import com.nitditto.payload.response.CabinClassResponse;
import com.nitditto.payload.response.FareCopyResponse;
import com.nitditto.payload.response.FlightResponse;
import com.nitditto.repository.BaggagePolicyRepository;
import com.nitditto.repository.FareRepository;
import com.nitditto.repository.FareRuleRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.FareCopyService;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FareCopyServiceImpl implements FareCopyService {

    private final FareRepository fareRepository;
    private final FareRuleRepository fareRuleRepository;
    private final BaggagePolicyRepository baggagePolicyRepository;
    private final AirlineOwnershipGuard ownershipGuard;
    private final FlightClient flightClient;
    private final SeatClient seatClient;

    @Override
    @Transactional
    public FareCopyResponse copyFares(final UUID userId, final FlightCopyRequest request) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        this.ownershipGuard.requireFlightOwned(airlineId, request.sourceFlightId());
        final List<Fare> sourceFares = this.fareRepository.findByFlightId(request.sourceFlightId());
        if (sourceFares.isEmpty()) {
            throw new BusinessException("Source flight has no fares to copy");
        }
        final List<UUID> targetIds = request.targetFlightIds().stream().distinct()
                .filter(id -> !id.equals(request.sourceFlightId())).toList();
        if (targetIds.isEmpty()) {
            throw new BusinessException("Choose at least one flight other than the source");
        }
        final Map<UUID, FlightResponse> targets = this.ownedTargets(airlineId, targetIds);
        final Map<CabinClassType, Map<UUID, CabinClassResponse>> cabinsByType = this.cabinsByType(sourceFares, targets);
        final Set<String> takenNames = new HashSet<>();
        for (final Fare fare : this.fareRepository.findByFlightIdIn(targetIds)) {
            takenNames.add(key(fare.getFlightId(), fare.getCabinClassId(), fare.getName()));
        }

        final List<Fare> copies = new ArrayList<>();
        final List<Fare> sourcesOfCopies = new ArrayList<>();
        int skipped = 0;
        for (final UUID targetId : targetIds) {
            final UUID aircraftId = targets.get(targetId).getAircraft().getId();
            for (final Fare fare : sourceFares) {
                final CabinClassResponse cabin = fare.getCabinClass() == null ? null
                        : cabinsByType.getOrDefault(fare.getCabinClass(), Map.of()).get(aircraftId);
                if (cabin == null || !takenNames.add(key(targetId, cabin.getId(), fare.getName()))) {
                    skipped++;
                    continue;
                }
                copies.add(fare.toBuilder().flightId(targetId).cabinClassId(cabin.getId()).build());
                sourcesOfCopies.add(fare);
            }
        }
        this.fareRepository.saveAll(copies);
        this.copyRulesAndBaggage(sourceFares, sourcesOfCopies, copies);
        log.info("Copied {} fares from flightId={} to {} flights, skipped={}", copies.size(),
                request.sourceFlightId(), targetIds.size(), skipped);
        return new FareCopyResponse(copies.size(), skipped);
    }

    // Chuyến của hãng khác hoặc không tồn tại trả 404 như mọi thao tác khác, không bỏ qua âm thầm.
    private Map<UUID, FlightResponse> ownedTargets(final UUID airlineId, final List<UUID> targetIds) {
        final Map<UUID, FlightResponse> targets = this.flightClient.getFlightsByIds(targetIds).getData();
        for (final UUID id : targetIds) {
            final FlightResponse flight = targets == null ? null : targets.get(id);
            if (flight == null || flight.getAirline() == null || flight.getAircraft() == null
                    || !airlineId.equals(flight.getAirline().getId())) {
                throw new ResourceNotFoundException("Flight", "id", id);
            }
        }
        return targets;
    }

    // Một lời gọi cho mỗi loại hạng ghế có trong giá vé nguồn (tối đa số giá trị của enum), không theo số chuyến.
    private Map<CabinClassType, Map<UUID, CabinClassResponse>> cabinsByType(final List<Fare> sourceFares,
            final Map<UUID, FlightResponse> targets) {
        final List<UUID> aircraftIds = targets.values().stream().map(flight -> flight.getAircraft().getId())
                .distinct().toList();
        final Map<CabinClassType, Map<UUID, CabinClassResponse>> cabinsByType = new EnumMap<>(CabinClassType.class);
        sourceFares.stream().map(Fare::getCabinClass).filter(Objects::nonNull).distinct().forEach(type ->
                cabinsByType.put(type, this.seatClient.getBookableByAircraftIds(type, aircraftIds).getData()));
        return cabinsByType;
    }

    private void copyRulesAndBaggage(final List<Fare> sourceFares, final List<Fare> sourcesOfCopies,
            final List<Fare> copies) {
        final List<UUID> sourceIds = sourceFares.stream().map(Fare::getId).toList();
        final Map<UUID, FareRules> rulesByFareId = this.fareRuleRepository.findByFareIdIn(sourceIds).stream()
                .collect(Collectors.toMap(FareRules::getFareId, Function.identity(), (first, second) -> first));
        final Map<UUID, BaggagePolicy> baggageByFareId = this.baggagePolicyRepository.findByFareIdIn(sourceIds)
                .stream().collect(Collectors.toMap(BaggagePolicy::getFareId, Function.identity(), (first, second) -> first));
        final List<FareRules> rules = new ArrayList<>();
        final List<BaggagePolicy> baggage = new ArrayList<>();
        for (int i = 0; i < copies.size(); i++) {
            final UUID sourceId = sourcesOfCopies.get(i).getId();
            final UUID copyId = copies.get(i).getId();
            final FareRules rule = rulesByFareId.get(sourceId);
            if (rule != null) {
                rules.add(rule.toBuilder().fareId(copyId).build());
            }
            final BaggagePolicy policy = baggageByFareId.get(sourceId);
            if (policy != null) {
                baggage.add(policy.toBuilder().fareId(copyId).build());
            }
        }
        this.fareRuleRepository.saveAll(rules);
        this.baggagePolicyRepository.saveAll(baggage);
    }

    private static String key(final UUID flightId, final UUID cabinClassId, final String name) {
        return flightId + "|" + cabinClassId + "|" + name;
    }
}
