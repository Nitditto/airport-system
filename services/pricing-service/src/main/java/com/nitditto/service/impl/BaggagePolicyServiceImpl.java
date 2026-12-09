package com.nitditto.service.impl;

import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.BaggagePolicyMapper;
import com.nitditto.model.BaggagePolicy;
import com.nitditto.payload.request.BaggagePolicyRequest;
import com.nitditto.payload.response.BaggagePolicyResponse;
import com.nitditto.repository.BaggagePolicyRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.BaggagePolicyService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BaggagePolicyServiceImpl implements BaggagePolicyService {

    private final BaggagePolicyRepository baggagePolicyRepository;
    private final AirlineOwnershipGuard ownershipGuard;

    @Override
    @Transactional
    public BaggagePolicyResponse createBaggagePolicy(final UUID userId,
            final BaggagePolicyRequest baggagePolicyRequest) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        this.ownershipGuard.findOwnedFare(airlineId, baggagePolicyRequest.getFareId());

        if (this.baggagePolicyRepository.existsByFareId(baggagePolicyRequest.getFareId())) {
            throw new BusinessException("Baggage policy already exists");
        }
        final BaggagePolicy baggagePolicy =
                BaggagePolicyMapper.toEntity(baggagePolicyRequest, baggagePolicyRequest.getFareId());
        baggagePolicy.setAirlineId(airlineId);
        final BaggagePolicy saved = this.baggagePolicyRepository.save(baggagePolicy);

        return BaggagePolicyMapper.toResponse(saved);
    }

    @Override
    public BaggagePolicyResponse getBaggagePolicyById(final UUID id) {
        final BaggagePolicy baggagePolicy = this.baggagePolicyRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("BaggagePolicy", "id", id));

        return BaggagePolicyMapper.toResponse(baggagePolicy);
    }

    @Override
    public BaggagePolicyResponse getBaggagePolicyByFareId(final UUID fareId) {
        final BaggagePolicy baggagePolicy = this.baggagePolicyRepository.findByFareId(fareId);
        return BaggagePolicyMapper.toResponse(baggagePolicy);
    }

    @Override
    public List<BaggagePolicyResponse> getBaggagePoliciesByAirlineId(final UUID airlineId) {
        return this.baggagePolicyRepository.findByAirlineId(airlineId).stream().map(
                BaggagePolicyMapper::toResponse
        ).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public BaggagePolicyResponse updateBaggagePolicy(final UUID userId, final UUID id,
            final BaggagePolicyRequest baggagePolicyRequest) {
        final BaggagePolicy baggagePolicy = this.findOwnedPolicy(userId, id);
        BaggagePolicyMapper.updateEntity(baggagePolicyRequest, baggagePolicy);
        final BaggagePolicy saved = this.baggagePolicyRepository.save(baggagePolicy);
        return BaggagePolicyMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public void deleteBaggagePolicy(final UUID userId, final UUID id) {
        final BaggagePolicy baggagePolicy = this.findOwnedPolicy(userId, id);
        this.baggagePolicyRepository.delete(baggagePolicy);
    }

    private BaggagePolicy findOwnedPolicy(final UUID userId, final UUID id) {
        final BaggagePolicy policy = this.baggagePolicyRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("BaggagePolicy", "id", id));
        try {
            this.ownershipGuard.findOwnedFare(this.ownershipGuard.writableAirlineIdOf(userId), policy.getFareId());
        } catch (final ResourceNotFoundException ex) {
            throw new ResourceNotFoundException("BaggagePolicy", "id", id);
        }
        return policy;
    }
}
