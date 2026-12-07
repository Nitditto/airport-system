package com.nitditto.service.impl;

import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.FareRuleMapper;
import com.nitditto.model.FareRules;
import com.nitditto.payload.request.FareRulesRequest;
import com.nitditto.payload.response.FareRulesResponse;
import com.nitditto.repository.FareRuleRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.FareRulesService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FareRulesServiceImpl implements FareRulesService {

    private final FareRuleRepository fareRuleRepository;
    private final AirlineOwnershipGuard ownershipGuard;

    @Override
    @Transactional
    public FareRulesResponse createFareRules(final UUID userId, final FareRulesRequest fareRulesRequest) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        this.ownershipGuard.findOwnedFare(airlineId, fareRulesRequest.getFareId());

        if (this.fareRuleRepository.existsByFareId(fareRulesRequest.getFareId())) {
            throw new BusinessException("Fare rules already exist for this fare");
        }

        final FareRules fareRules = FareRuleMapper.toEntity(fareRulesRequest, fareRulesRequest.getFareId());
        fareRules.setAirlineId(airlineId);
        final FareRules savedFareRules = this.fareRuleRepository.save(fareRules);
        return FareRuleMapper.toResponse(savedFareRules);
    }

    @Override
    public FareRulesResponse getFareRulesById(final UUID id) {
        final FareRules fareRules = this.fareRuleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("FareRules", "id", id));

        return FareRuleMapper.toResponse(fareRules);
    }

    @Override
    public FareRulesResponse getFareRulesByFareId(final UUID fareId) {
        final FareRules fareRules = this.fareRuleRepository.findByFareId(fareId);

        return FareRuleMapper.toResponse(fareRules);
    }

    @Override
    public List<FareRulesResponse> getFareRulesByAirlineId(final UUID airlineId) {
        return this.fareRuleRepository.findByAirlineId(airlineId).stream()
                .map(FareRuleMapper::toResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public FareRulesResponse updateFareRules(final UUID userId, final UUID id,
            final FareRulesRequest fareRulesRequest) {
        final FareRules fareRules = this.findOwnedFareRules(userId, id);
        FareRuleMapper.updateEntity(fareRulesRequest, fareRules);
        final FareRules savedFareRules = this.fareRuleRepository.save(fareRules);

        return FareRuleMapper.toResponse(savedFareRules);
    }

    @Override
    @Transactional
    public void deleteFareRules(final UUID userId, final UUID id) {
        final FareRules fareRules = this.findOwnedFareRules(userId, id);
        this.fareRuleRepository.delete(fareRules);
    }

    // Suy sở hữu từ fare (không dùng cột airlineId: dữ liệu cũ từng nhận giá trị này từ body).
    private FareRules findOwnedFareRules(final UUID userId, final UUID id) {
        final FareRules fareRules = this.fareRuleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("FareRules", "id", id));
        try {
            this.ownershipGuard.findOwnedFare(this.ownershipGuard.writableAirlineIdOf(userId), fareRules.getFareId());
        } catch (final ResourceNotFoundException ex) {
            throw new ResourceNotFoundException("FareRules", "id", id);
        }
        return fareRules;
    }
}
