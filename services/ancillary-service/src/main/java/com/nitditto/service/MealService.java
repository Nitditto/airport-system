package com.nitditto.service;

import com.nitditto.payload.request.ImageUploadRequest;
import com.nitditto.payload.response.ImageUploadResponse;
import com.nitditto.payload.request.MealRequest;
import com.nitditto.payload.response.MealResponse;

import java.util.List;
import java.util.UUID;

public interface MealService {
  ImageUploadResponse createImageUpload(UUID userId, ImageUploadRequest request);

  MealResponse createMeal(UUID userId, MealRequest request);

  MealResponse getMealById(UUID id);

  MealResponse updateMeal(UUID userId, UUID id, MealRequest request);

  List<MealResponse> getByAirlineId(UUID userId);

  void deleteMealById(UUID userId, UUID id);

  MealResponse updateAvailability(UUID userId, UUID id, Boolean availability);

}
