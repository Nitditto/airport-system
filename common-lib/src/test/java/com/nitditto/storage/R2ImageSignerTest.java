package com.nitditto.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nitditto.exception.BusinessException;
import com.nitditto.payload.request.ImageUploadRequest;
import com.nitditto.payload.response.ImageUploadResponse;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class R2ImageSignerTest {

  private final R2ImageSigner signer =
      new R2ImageSigner("acc123", "key", "secret", "my-bucket", "https://pub.example.dev/");

  @Test
  void signsUploadBoundToTypeAndSize() {
    final ImageUploadResponse response = this.signer.sign("meals/a1", new ImageUploadRequest("image/png", 1234L));

    final String url = URLDecoder.decode(response.uploadUrl(), StandardCharsets.UTF_8);
    assertTrue(url.startsWith("https://acc123.r2.cloudflarestorage.com/my-bucket/meals/a1/"), url);
    assertTrue(url.contains("X-Amz-SignedHeaders=content-length;content-type;host"), url);
    assertTrue(url.contains("X-Amz-Expires=300"), url);
    assertTrue(!url.contains("x-amz-checksum"), url);
    assertTrue(response.publicUrl().startsWith("https://pub.example.dev/meals/a1/"), response.publicUrl());
    assertTrue(response.publicUrl().endsWith(".png"), response.publicUrl());
  }

  @Test
  void rejectsTypesOutsideTheAllowList() {
    for (final String type : new String[] {"image/svg+xml", "text/html", "application/pdf"}) {
      assertThrows(BusinessException.class, () -> this.signer.sign("x", new ImageUploadRequest(type, 10L)), type);
    }
  }

  @Test
  void rejectsEmptyAndOversizedFiles() {
    assertThrows(BusinessException.class, () -> this.signer.sign("x", new ImageUploadRequest("image/png", 0L)));
    assertThrows(BusinessException.class,
        () -> this.signer.sign("x", new ImageUploadRequest("image/png", 2L * 1024 * 1024 + 1)));
  }

  @Test
  void refusesWhenNotConfigured() {
    final R2ImageSigner unconfigured = new R2ImageSigner("", "", "", "", "");
    final BusinessException ex = assertThrows(BusinessException.class,
        () -> unconfigured.sign("x", new ImageUploadRequest("image/png", 10L)));
    assertEquals("Image upload is not configured", ex.getMessage());
  }
}
