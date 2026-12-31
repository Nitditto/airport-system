package com.nitditto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.nitditto.enums.AirlineStatus;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.model.Airline;
import com.nitditto.payload.request.ImageUploadRequest;
import com.nitditto.payload.response.ImageUploadResponse;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.impl.AirlineServiceImpl;
import com.nitditto.storage.R2ImageSigner;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AirlineLogoUploadTest {

  @Mock
  private AirlineRepository airlineRepository;
  @Mock
  private R2ImageSigner imageSigner;
  @InjectMocks
  private AirlineServiceImpl service;

  private final UUID ownerId = UUID.randomUUID();
  private final ImageUploadRequest request = new ImageUploadRequest("image/png", 10L);

  @Test
  void signsUnderTheOwnersOwnAirline() {
    final Airline airline = Airline.builder().ownerId(this.ownerId).status(AirlineStatus.ACTIVE).build();
    airline.setId(UUID.randomUUID());
    final ImageUploadResponse signed = new ImageUploadResponse("u", "p");
    when(this.airlineRepository.findByOwnerId(this.ownerId)).thenReturn(Optional.of(airline));
    when(this.imageSigner.sign("airlines/" + airline.getId(), this.request)).thenReturn(signed);

    assertEquals(signed, this.service.createLogoUpload(this.ownerId, this.request));
    verify(this.imageSigner).sign(any(), any());
  }

  @Test
  void refusesOwnerWithoutAirline() {
    when(this.airlineRepository.findByOwnerId(this.ownerId)).thenReturn(Optional.empty());

    assertThrows(ResourceNotFoundException.class,
        () -> this.service.createLogoUpload(this.ownerId, this.request));
    verifyNoInteractions(this.imageSigner);
  }
}
