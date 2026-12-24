package com.nitditto.controller;

import com.nitditto.exception.BusinessException;
import com.nitditto.payload.response.ApiResponse;
import com.nitditto.payload.response.ImportResult;
import com.nitditto.service.MasterDataImportService;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminMasterDataImportController {

  private final MasterDataImportService importService;

  @PostMapping(path = "/cities/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<ApiResponse<ImportResult>> importCities(@RequestHeader("X-User-Id") final UUID userId,
      @RequestParam("file") final MultipartFile file) {
    return ResponseEntity.ok(ApiResponse.success(read(file, csv -> this.importService.importCities(userId, csv))));
  }

  @PostMapping(path = "/airports/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<ApiResponse<ImportResult>> importAirports(@RequestHeader("X-User-Id") final UUID userId,
      @RequestParam("file") final MultipartFile file) {
    return ResponseEntity.ok(ApiResponse.success(read(file, csv -> this.importService.importAirports(userId, csv))));
  }

  private static ImportResult read(final MultipartFile file, final Function<InputStream, ImportResult> importer) {
    if (file.isEmpty()) {
      throw new BusinessException("CSV file is empty");
    }
    try (InputStream input = file.getInputStream()) {
      return importer.apply(input);
    } catch (final IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }
}
