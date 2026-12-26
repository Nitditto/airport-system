package com.nitditto.service;

import com.nitditto.enums.UserStatus;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.request.CreateStaffRequest;
import com.nitditto.payload.response.CreatedUserResponse;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface AirlineStaffService {

  Page<UserDTO> listStaff(UUID airlineId, Pageable pageable);

  CreatedUserResponse createStaff(UUID ownerId, UUID airlineId, CreateStaffRequest request);

  /** Chỉ đổi được nhân viên của chính hãng; nhân viên hãng khác báo 404. */
  UserDTO updateStaffStatus(UUID ownerId, UUID airlineId, UUID staffId, UserStatus status);
}
