package com.nitditto.payload.response;

import com.nitditto.enums.WalletEntryType;
import java.time.Instant;
import java.util.UUID;

/** {@code amount} có dấu: dương là tiền vào ví, âm là tiền ra. {@code bookingId} null với lần cấp số dư đầu. */
public record WalletEntryResponse(UUID id, WalletEntryType type, double amount, UUID bookingId, Instant createdAt, String counterpartyCode, String note) {
}
