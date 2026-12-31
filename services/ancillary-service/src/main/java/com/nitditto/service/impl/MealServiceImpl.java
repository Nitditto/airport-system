package com.nitditto.service.impl;

import com.nitditto.payload.request.ImageUploadRequest;
import com.nitditto.payload.response.ImageUploadResponse;
import com.nitditto.storage.R2ImageSigner;
import com.nitditto.client.AirlineClient;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.MealMapper;
import com.nitditto.model.Meal;
import com.nitditto.payload.request.MealRequest;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.MealResponse;
import com.nitditto.repository.MealRepository;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.MealService;

import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class MealServiceImpl implements MealService {

    private final MealRepository mealRepository;
    private final AirlineClient airlineClient;
    private final AirlineOwnershipGuard ownershipGuard;
    private final R2ImageSigner imageSigner;

    // Gọi Feign để lấy hãng: không giữ transaction trong lúc đó.
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ImageUploadResponse createImageUpload(final UUID userId, final ImageUploadRequest request) {
        return this.imageSigner.sign("meals/" + this.ownershipGuard.writableAirlineIdOf(userId), request);
    }

    @Override
    @Transactional
    public MealResponse createMeal(final UUID userId, final MealRequest request) {

        AirlineResponse airlineResponse = airlineClient.getAirlineByOwner(userId).getData();
        if (this.mealRepository.existsByCodeAndAirlineId(request.getCode(), airlineResponse.getId())) {
            throw new BusinessException(
                    "Meal code '%s' already exists".formatted(request.getCode()));
        }

        final Meal meal = Meal.builder()
                .code(request.getCode())
                .name(request.getName())
                .mealType(request.getMealType())
                .dietaryRestriction(request.getDietaryRestriction())
                .ingredients(request.getIngredients())
                .imageUrl(request.getImageUrl())
                .requiresAdvanceBooking(
                        request.getRequiresAdvanceBooking() != null ? request.getRequiresAdvanceBooking() : false)
                .advanceBookingHours(request.getAdvanceBookingHours())
                .defaultPrice(request.getDefaultPrice())
                .displayOrder(request.getDisplayOrder() != null ? request.getDisplayOrder() : 0)
                .airlineId(airlineResponse.getId())
                .build();

        final Meal saved = this.mealRepository.saveAndFlush(meal);
        return MealMapper.toResponse(saved);
    }

    @Override
    public MealResponse getMealById(final UUID id) {
        final Meal meal = this.mealRepository.findById(id).orElseThrow(
                () -> new ResourceNotFoundException("Meal", "id", id));
        return MealMapper.toResponse(meal);
    }

    @Override
    @Transactional
    public MealResponse updateMeal(final UUID userId, final UUID id, final MealRequest request) {
        final UUID airlineId = this.ownershipGuard.writableAirlineIdOf(userId);
        final Meal meal = this.findOwnedMeal(airlineId, id);

        if (this.mealRepository.existsByAirlineIdAndCodeAndIdNot(airlineId, request.getCode(), id)) {
            throw new BusinessException(
                    "Meal code '%s' already exists".formatted(request.getCode()));
        }

        meal.setCode(request.getCode());
        meal.setName(request.getName());
        meal.setMealType(request.getMealType());
        meal.setDietaryRestriction(request.getDietaryRestriction());
        meal.setIngredients(request.getIngredients());
        meal.setImageUrl(request.getImageUrl());
        if (request.getRequiresAdvanceBooking() != null) {
            meal.setRequiresAdvanceBooking(request.getRequiresAdvanceBooking());
        }
        meal.setAdvanceBookingHours(request.getAdvanceBookingHours());
        meal.setDefaultPrice(request.getDefaultPrice());
        if (request.getDisplayOrder() != null) {
            meal.setDisplayOrder(request.getDisplayOrder());
        }

        final Meal updated = this.mealRepository.saveAndFlush(meal);
        return MealMapper.toResponse(updated);
    }

    @Override
    public List<MealResponse> getByAirlineId(final UUID userId) {
        AirlineResponse airlineResponse = airlineClient.getAirlineByOwner(userId).getData();
        return this.mealRepository.findByAirlineId(airlineResponse.getId())
                .stream().map(MealMapper::toResponse).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void deleteMealById(final UUID userId, final UUID id) {
        this.mealRepository.delete(this.findOwnedMeal(this.ownershipGuard.writableAirlineIdOf(userId), id));
    }

    @Override
    @Transactional
    public MealResponse updateAvailability(final UUID userId, final UUID id, final Boolean availability) {
        final Meal meal = this.findOwnedMeal(this.ownershipGuard.writableAirlineIdOf(userId), id);
        meal.setAvailable(availability);
        final Meal updated = this.mealRepository.saveAndFlush(meal);
        return MealMapper.toResponse(updated);
    }

    private Meal findOwnedMeal(final UUID airlineId, final UUID id) {
        final Meal meal = this.mealRepository.findById(id).orElseThrow(
                () -> new ResourceNotFoundException("Meal", "id", id));
        this.ownershipGuard.requireSameAirline(airlineId, meal.getAirlineId(), "Meal", id);
        return meal;
    }
}
