package com.nitditto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.nitditto.payload.request.ImageUploadRequest;
import com.nitditto.payload.response.ImageUploadResponse;
import com.nitditto.service.AirlineOwnershipGuard;
import com.nitditto.service.impl.MealServiceImpl;
import com.nitditto.storage.R2ImageSigner;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MealImageUploadTest {

  @Mock
  private AirlineOwnershipGuard ownershipGuard;
  @Mock
  private R2ImageSigner imageSigner;
  @InjectMocks
  private MealServiceImpl service;

  @Test
  void signsUnderTheWritableAirlineOfTheCaller() {
    final UUID userId = UUID.randomUUID();
    final UUID airlineId = UUID.randomUUID();
    final ImageUploadRequest request = new ImageUploadRequest("image/webp", 10L);
    final ImageUploadResponse signed = new ImageUploadResponse("u", "p");
    when(this.ownershipGuard.writableAirlineIdOf(userId)).thenReturn(airlineId);
    when(this.imageSigner.sign("meals/" + airlineId, request)).thenReturn(signed);

    assertEquals(signed, this.service.createImageUpload(userId, request));
  }
}
