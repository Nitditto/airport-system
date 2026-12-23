package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.UserRole;
import com.nitditto.model.AuditLog;
import com.nitditto.model.User;
import com.nitditto.payload.event.AuditEvent;
import com.nitditto.payload.response.AuditLogResponse;
import com.nitditto.repository.AuditLogRepository;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.impl.AuditServiceImpl;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

@ExtendWith(MockitoExtension.class)
class AuditServiceImplTest {

  @Mock
  private AuditLogRepository auditLogRepository;
  @Mock
  private UserRepository userRepository;
  @InjectMocks
  private AuditServiceImpl service;

  private static AuditEvent event(final UUID actorId) {
    return AuditEvent.of(Instant.parse("2026-12-24T01:00:00Z"), actorId, UserRole.ROLE_SYSTEM_ADMIN, "USER_LOCKED",
        "USER", UUID.randomUUID(), null, Map.of("reason", "spam"));
  }

  @Test
  void recordStoresNewEvent() {
    final AuditEvent event = event(UUID.randomUUID());
    when(this.auditLogRepository.existsByEventId(event.eventId())).thenReturn(false);

    this.service.record(event);

    verify(this.auditLogRepository).saveAndFlush(any(AuditLog.class));
  }

  @Test
  void recordSkipsEventAlreadyStored() {
    final AuditEvent event = event(UUID.randomUUID());
    when(this.auditLogRepository.existsByEventId(event.eventId())).thenReturn(true);

    this.service.record(event);

    verify(this.auditLogRepository, never()).saveAndFlush(any());
  }

  @Test
  void recordSwallowsDuplicateThatRacedPastTheCheck() {
    final AuditEvent event = event(UUID.randomUUID());
    when(this.auditLogRepository.existsByEventId(event.eventId())).thenReturn(false);
    when(this.auditLogRepository.saveAndFlush(any(AuditLog.class))).thenThrow(new DataIntegrityViolationException("dup"));

    this.service.record(event);

    verify(this.auditLogRepository, times(1)).saveAndFlush(any(AuditLog.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void searchResolvesActorNamesWithOneUserLookup() {
    final UUID known = UUID.randomUUID();
    final UUID gone = UUID.randomUUID();
    final AuditLog a = AuditLog.builder().actorId(known).actorRole(UserRole.ROLE_SYSTEM_ADMIN).action("A").build();
    final AuditLog b = AuditLog.builder().actorId(known).actorRole(UserRole.ROLE_SYSTEM_ADMIN).action("B").build();
    final AuditLog c = AuditLog.builder().actorId(gone).actorRole(UserRole.ROLE_SYSTEM_ADMIN).action("C").build();
    final PageRequest pageable = PageRequest.of(0, 20);
    when(this.auditLogRepository.findAll(any(Specification.class), any(org.springframework.data.domain.Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(a, b, c), pageable, 3));
    final User admin = User.builder().fullName("Admin Demo").email("admin@example.com").build();
    admin.setId(known);
    when(this.userRepository.findAllById(any())).thenReturn(List.of(admin));

    final Page<AuditLogResponse> result = this.service.search(null, null, null, null, null, null, pageable);

    assertThat(result.getContent()).extracting(AuditLogResponse::getActorName)
        .containsExactly("Admin Demo", "Admin Demo", null);
    verify(this.userRepository, times(1)).findAllById(any());
  }
}
