package com.nitditto.client;

import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.response.ApiResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "user-service")
public interface UserClient {

  @PostMapping("/internal/users/batch-by-ids")
  ApiResponse<Map<UUID, UserDTO>> getUsersByIds(@RequestBody List<UUID> ids);
}
