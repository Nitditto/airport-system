package com.nitditto.storage;

import com.nitditto.exception.BusinessException;
import com.nitditto.payload.request.ImageUploadRequest;
import com.nitditto.payload.response.ImageUploadResponse;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Ký link để trình duyệt PUT ảnh công khai (logo, suất ăn) thẳng lên Cloudflare R2. Loại và dung lượng file nằm trong
 * chữ ký, nên R2 từ chối file khác với đã khai. Thiếu cấu hình thì service vẫn chạy, chỉ từ chối upload.
 */
public class R2ImageSigner {

  static final long MAX_BYTES = 2L * 1024 * 1024;
  private static final Duration LINK_LIFETIME = Duration.ofMinutes(5);
  // Không có SVG: SVG chạy được script khi mở trực tiếp.
  private static final Map<String, String> EXTENSIONS =
      Map.of("image/png", ".png", "image/jpeg", ".jpg", "image/webp", ".webp");

  private final String bucket;
  private final String publicBaseUrl;
  private final S3Presigner presigner;

  public R2ImageSigner(final String accountId, final String accessKeyId, final String secretAccessKey,
      final String bucket, final String publicBaseUrl) {
    this.bucket = bucket;
    this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    final boolean configured = !accountId.isBlank() && !accessKeyId.isBlank() && !secretAccessKey.isBlank()
        && !bucket.isBlank() && !publicBaseUrl.isBlank();
    this.presigner = !configured ? null : S3Presigner.builder()
        .endpointOverride(URI.create("https://" + accountId + ".r2.cloudflarestorage.com"))
        .region(Region.of("auto"))
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKeyId, secretAccessKey)))
        .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
        .build();
  }

  public ImageUploadResponse sign(final String keyPrefix, final ImageUploadRequest request) {
    if (this.presigner == null) {
      throw new BusinessException("Image upload is not configured");
    }
    final String extension = EXTENSIONS.get(request.contentType());
    if (extension == null) {
      throw new BusinessException("Only PNG, JPEG or WebP images are allowed");
    }
    if (request.size() <= 0 || request.size() > MAX_BYTES) {
      throw new BusinessException("Image must be at most 2 MB");
    }
    final String key = keyPrefix + "/" + UUID.randomUUID() + extension;
    final String uploadUrl = this.presigner.presignPutObject(presign -> presign
        .signatureDuration(LINK_LIFETIME)
        .putObjectRequest(put -> put.bucket(this.bucket).key(key)
            .contentType(request.contentType()).contentLength(request.size())))
        .url().toString();
    return new ImageUploadResponse(uploadUrl, this.publicBaseUrl + "/" + key);
  }
}
