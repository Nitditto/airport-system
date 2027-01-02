package com.nitditto.payload.response;

import java.time.Instant;
import java.util.UUID;

// fullName, email là null khi user-service không trả lời được.
public record AdminWalletResponse(UUID userId, String code, double balance, String fullName, String email,
    Instant createdAt) {
}
