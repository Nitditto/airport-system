package com.nitditto.service.impl;

import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.SavedPassenger;
import com.nitditto.payload.request.SavedPassengerRequest;
import com.nitditto.payload.response.SavedPassengerResponse;
import com.nitditto.repository.SavedPassengerRepository;
import com.nitditto.service.SavedPassengerService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SavedPassengerServiceImpl implements SavedPassengerService {

  static final int MAX_PER_USER = 20;

  private final SavedPassengerRepository savedPassengerRepository;

  @Override
  public Page<SavedPassengerResponse> getSavedPassengers(final UUID userId, final Pageable pageable) {
    return this.savedPassengerRepository.findByUserId(userId, pageable).map(SavedPassengerServiceImpl::toResponse);
  }

  @Override
  @Transactional
  public SavedPassengerResponse savePassenger(final UUID userId, final SavedPassengerRequest request) {
    final String firstName = request.firstName().trim();
    final String lastName = request.lastName().trim();
    final SavedPassenger passenger = this.savedPassengerRepository
        .findFirstByUserIdAndFirstNameIgnoreCaseAndLastNameIgnoreCaseAndDateOfBirth(userId, firstName, lastName,
            request.dateOfBirth())
        .orElseGet(() -> {
          if (this.savedPassengerRepository.countByUserId(userId) >= MAX_PER_USER) {
            throw new BusinessException("You can save at most " + MAX_PER_USER + " passengers");
          }
          return SavedPassenger.builder().userId(userId).build();
        });
    passenger.setFirstName(firstName);
    passenger.setLastName(lastName);
    passenger.setDateOfBirth(request.dateOfBirth());
    passenger.setGender(request.gender());
    passenger.setNationality(blankToNull(request.nationality()));
    passenger.setEmail(blankToNull(request.email()));
    passenger.setPhone(blankToNull(request.phone()));
    final SavedPassenger saved = this.savedPassengerRepository.save(passenger);
    log.info("Saved passenger stored: userId={} savedPassengerId={}", userId, saved.getId());
    return toResponse(saved);
  }

  @Override
  @Transactional
  public void deleteSavedPassenger(final UUID userId, final UUID id) {
    // Của người khác trả 404 như không tồn tại.
    final SavedPassenger passenger = this.savedPassengerRepository.findByIdAndUserId(id, userId)
        .orElseThrow(() -> new ResourceNotFoundException("SavedPassenger", "id", id));
    this.savedPassengerRepository.delete(passenger);
  }

  private static String blankToNull(final String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static SavedPassengerResponse toResponse(final SavedPassenger passenger) {
    return new SavedPassengerResponse(passenger.getId(), passenger.getFirstName(), passenger.getLastName(),
        passenger.getDateOfBirth(), passenger.getGender(), passenger.getNationality(), passenger.getEmail(),
        passenger.getPhone());
  }
}
