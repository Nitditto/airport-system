package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.Gender;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.SavedPassenger;
import com.nitditto.payload.request.SavedPassengerRequest;
import com.nitditto.repository.SavedPassengerRepository;
import com.nitditto.service.impl.SavedPassengerServiceImpl;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SavedPassengerServiceTest {

  @Mock
  private SavedPassengerRepository repository;

  private SavedPassengerServiceImpl service;

  private final UUID userId = UUID.randomUUID();
  private final LocalDate dob = LocalDate.of(1990, 4, 12);

  @BeforeEach
  void setUp() {
    this.service = new SavedPassengerServiceImpl(this.repository);
  }

  @Test
  void savePassenger_samePersonAgain_updatesInsteadOfDuplicating() {
    final SavedPassenger existing = SavedPassenger.builder().userId(this.userId).firstName("Lan").lastName("Tran")
        .dateOfBirth(this.dob).gender(Gender.FEMALE).phone("0900000000").build();
    when(this.repository.findFirstByUserIdAndFirstNameIgnoreCaseAndLastNameIgnoreCaseAndDateOfBirth(
        this.userId, "Lan", "Tran", this.dob)).thenReturn(Optional.of(existing));
    when(this.repository.save(existing)).thenReturn(existing);

    final var response = this.service.savePassenger(this.userId,
        new SavedPassengerRequest(" Lan ", "Tran", this.dob, Gender.FEMALE, "VN", "", "0912345678"));

    assertThat(response.phone()).isEqualTo("0912345678");
    assertThat(response.email()).isNull();
    verify(this.repository, never()).countByUserId(any());
  }

  @Test
  void savePassenger_newPersonOverTheLimit_isRejected() {
    when(this.repository.findFirstByUserIdAndFirstNameIgnoreCaseAndLastNameIgnoreCaseAndDateOfBirth(
        this.userId, "Minh", "Le", this.dob)).thenReturn(Optional.empty());
    when(this.repository.countByUserId(this.userId)).thenReturn(20L);

    assertThatThrownBy(() -> this.service.savePassenger(this.userId,
        new SavedPassengerRequest("Minh", "Le", this.dob, Gender.MALE, null, null, null)))
        .isInstanceOf(BusinessException.class);
    verify(this.repository, never()).save(any());
  }

  @Test
  void deleteSavedPassenger_ofAnotherUser_isNotFound() {
    final UUID id = UUID.randomUUID();
    when(this.repository.findByIdAndUserId(id, this.userId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> this.service.deleteSavedPassenger(this.userId, id))
        .isInstanceOf(ResourceNotFoundException.class);
    verify(this.repository, never()).delete(any());
  }
}
