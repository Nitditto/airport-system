package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.User;
import com.nitditto.payload.request.CreateStaffRequest;
import com.nitditto.payload.response.CreatedUserResponse;
import com.nitditto.repository.UserRepository;
import com.nitditto.service.impl.AirlineStaffServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AirlineStaffServiceTest {

  @Mock
  private UserRepository userRepository;
  @Mock
  private PasswordEncoder passwordEncoder;
  @Mock
  private ApplicationEventPublisher events;
  @Spy
  private Clock clock = Clock.fixed(Instant.parse("2026-12-26T01:00:00Z"), ZoneOffset.UTC);
  @InjectMocks
  private AirlineStaffServiceImpl service;

  private final UUID ownerId = UUID.randomUUID();
  private final UUID airlineId = UUID.randomUUID();

  @Test
  void createStaff_makesAStaffAccountOfTheCallersAirline_withATemporaryPassword() {
    when(this.userRepository.existsByEmail("staff@vn.com")).thenReturn(false);
    when(this.passwordEncoder.encode(anyString())).thenReturn("hash");
    when(this.userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

    final CreatedUserResponse created = this.service.createStaff(this.ownerId, this.airlineId,
        new CreateStaffRequest(" Lan ", " staff@vn.com ", " "));

    assertThat(created.getTemporaryPassword()).hasSize(16);
    assertThat(created.getUser().getRole()).isEqualTo(UserRole.ROLE_AIRLINE_STAFF);
    assertThat(created.getUser().getEmail()).isEqualTo("staff@vn.com");
  }

  @Test
  void createStaff_rejectsAnEmailInUse() {
    when(this.userRepository.existsByEmail("a@b.com")).thenReturn(true);

    assertThatThrownBy(() -> this.service.createStaff(this.ownerId, this.airlineId,
        new CreateStaffRequest("A", "a@b.com", null))).isInstanceOf(BusinessException.class);
  }

  @Test
  void lockingStaff_revokesTheirTokens() {
    final User staff = User.builder().email("s@vn.com").fullName("S").role(UserRole.ROLE_AIRLINE_STAFF)
        .airlineId(this.airlineId).status(UserStatus.ACTIVE).build();
    final UUID staffId = UUID.randomUUID();
    when(this.userRepository.findByIdAndAirlineIdAndRole(staffId, this.airlineId, UserRole.ROLE_AIRLINE_STAFF))
        .thenReturn(Optional.of(staff));
    when(this.userRepository.save(staff)).thenReturn(staff);

    this.service.updateStaffStatus(this.ownerId, this.airlineId, staffId, UserStatus.LOCKED);

    assertThat(staff.getStatus()).isEqualTo(UserStatus.LOCKED);
    assertThat(staff.getTokenVersion()).isEqualTo(1);
  }

  @Test
  void staffOfAnotherAirline_isNotFound() {
    final UUID staffId = UUID.randomUUID();
    when(this.userRepository.findByIdAndAirlineIdAndRole(staffId, this.airlineId, UserRole.ROLE_AIRLINE_STAFF))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> this.service.updateStaffStatus(this.ownerId, this.airlineId, staffId,
        UserStatus.LOCKED)).isInstanceOf(ResourceNotFoundException.class);
  }
}
