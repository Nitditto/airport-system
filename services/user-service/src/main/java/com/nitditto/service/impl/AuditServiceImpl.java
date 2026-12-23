package com.nitditto.service.impl;

import com.nitditto.Mapper.AuditLogMapper;
import com.nitditto.Mapper.UserMapper;
import com.nitditto.model.AuditLog;
import com.nitditto.model.User;
import com.nitditto.payload.dto.UserDTO;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.response.AuditLogResponse;
import com.nitditto.repository.AuditLogRepository;
import com.nitditto.repository.UserRepository;
import com.nitditto.repository.spec.AuditLogSpecs;
import com.nitditto.service.AuditService;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditServiceImpl implements AuditService {

  private final AuditLogRepository auditLogRepository;
  private final UserRepository userRepository;

  // Không đặt @Transactional ở đây: nếu hai bản của cùng event ghi song song, lần ghi thua bị DataIntegrityViolation và
  // phải bắt được ở ngoài transaction của repository thì mới bỏ qua êm.
  @Override
  public void record(final AuditEvent event) {
    if (this.auditLogRepository.existsByEventId(event.eventId())) {
      log.debug("Audit event already stored eventId={}", event.eventId());
      return;
    }
    try {
      this.auditLogRepository.saveAndFlush(AuditLogMapper.toEntity(event));
    } catch (final DataIntegrityViolationException ex) {
      log.info("Audit event stored concurrently, skipped eventId={}", event.eventId());
    }
  }

  @Override
  @Transactional(readOnly = true)
  public Page<AuditLogResponse> search(final UUID actorId, final String action, final String resourceType,
      final UUID resourceId, final Instant from, final Instant to, final Pageable pageable) {
    final Page<AuditLog> page = this.auditLogRepository.findAll(Specification.where(AuditLogSpecs.actor(actorId))
        .and(AuditLogSpecs.action(action)).and(AuditLogSpecs.resourceType(resourceType))
        .and(AuditLogSpecs.resourceId(resourceId)).and(AuditLogSpecs.from(from)).and(AuditLogSpecs.to(to)), pageable);
    final Set<UUID> actorIds = page.getContent().stream().map(AuditLog::getActorId).collect(Collectors.toSet());
    final Map<UUID, UserDTO> actors = this.userRepository.findAllById(actorIds).stream()
        .collect(Collectors.toMap(User::getId, UserMapper::toDTO));
    return page.map(entry -> AuditLogMapper.toResponse(entry, actors.get(entry.getActorId())));
  }
}
