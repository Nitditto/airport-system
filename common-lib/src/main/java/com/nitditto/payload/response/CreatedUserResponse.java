package com.nitditto.payload.response;

import com.nitditto.payload.dto.UserDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** temporaryPassword chỉ xuất hiện ở đúng response tạo này; server chỉ lưu bản băm nên không xem lại được. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreatedUserResponse {

  private UserDTO user;
  private String temporaryPassword;
}
