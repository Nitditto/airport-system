package com.nitditto.service;

import com.nitditto.payload.request.FareRulesRequest;
import com.nitditto.payload.response.FareRulesResponse;

import java.util.List;
import java.util.UUID;

public interface FareRulesService {
    FareRulesResponse createFareRules(UUID userId, FareRulesRequest fareRulesRequest);

    FareRulesResponse getFareRulesById(UUID id);

    FareRulesResponse getFareRulesByFareId(UUID fareId);

    List<FareRulesResponse> getFareRulesByAirlineId(UUID airlineId);

    FareRulesResponse updateFareRules(UUID userId, UUID id, FareRulesRequest fareRulesRequest);

    void deleteFareRules(UUID userId, UUID id);
}
