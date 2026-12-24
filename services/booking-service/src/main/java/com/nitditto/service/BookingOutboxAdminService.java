package com.nitditto.service;

import com.nitditto.model.BookingOutboxEvent;
import com.nitditto.payload.response.OutboxEventResponse;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface BookingOutboxAdminService {

  Page<OutboxEventResponse> list(BookingOutboxEvent.Status status, Pageable pageable);

  /**
   * Đưa một dòng FAILED về PENDING để relay gửi lại. Từ chối khi booking đã sang trạng thái khác event (gửi lại
   * sẽ ra email sai, ví dụ "đã xác nhận" sau khi đã huỷ).
   */
  OutboxEventResponse retry(UUID id, UUID actorId);
}
