package com.nitditto.service;

import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.response.AuditLogResponse;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface AuditService {

  /** Lưu một event; nhận lại cùng {@code eventId} thì bỏ qua (Kafka có thể giao trùng). */
  void record(AuditEvent event);

  /** Lọc theo người thực hiện, thao tác, đối tượng và khoảng thời gian {@code [from, to)}; mọi tham số đều tuỳ chọn. */
  Page<AuditLogResponse> search(UUID actorId, String action, String resourceType, UUID resourceId, Instant from,
      Instant to, Pageable pageable);
}
