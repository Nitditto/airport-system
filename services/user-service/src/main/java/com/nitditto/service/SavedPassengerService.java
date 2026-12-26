package com.nitditto.service;

import com.nitditto.payload.request.SavedPassengerRequest;
import com.nitditto.payload.response.SavedPassengerResponse;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface SavedPassengerService {

  Page<SavedPassengerResponse> getSavedPassengers(UUID userId, Pageable pageable);

  /** Cùng họ, tên, ngày sinh với một hành khách đã lưu thì cập nhật hành khách đó thay vì tạo bản mới. */
  SavedPassengerResponse savePassenger(UUID userId, SavedPassengerRequest request);

  void deleteSavedPassenger(UUID userId, UUID id);
}
