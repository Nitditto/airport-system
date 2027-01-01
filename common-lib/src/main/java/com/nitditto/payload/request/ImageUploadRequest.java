package com.nitditto.payload.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ImageUploadRequest(@NotBlank String contentType, @NotNull Long size) {
}
