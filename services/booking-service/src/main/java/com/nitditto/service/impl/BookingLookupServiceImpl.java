package com.nitditto.service.impl;

import com.nitditto.exception.BusinessException;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingLookupToken;
import com.nitditto.payload.event.BookingLookupRequestedEvent;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.repository.BookingLookupTokenRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingLookupService;
import com.nitditto.service.BookingService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

@Slf4j
@Service
@RequiredArgsConstructor
// Dựng BookingResponse gọi các service khác: không giữ DB connection/khoá suốt các lời gọi mạng.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class BookingLookupServiceImpl implements BookingLookupService {

  static final Duration TTL = Duration.ofMinutes(30);
  static final int MAX_REQUESTS_PER_HOUR = 3;
  private static final String INVALID = "Lookup link is invalid, used or expired";
  private static final int TOKEN_BYTES = 32;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final BookingRepository bookingRepository;
  private final BookingLookupTokenRepository tokenRepository;
  private final BookingService bookingService;
  private final ApplicationEventPublisher events;
  private final TransactionOperations transactionOperations;
  private final Clock clock;

  @Override
  @Transactional
  public void requestLink(final String bookingReference, final String email) {
    final Booking booking = this.bookingRepository
        .findByBookingReference(bookingReference.trim().toUpperCase(Locale.ROOT)).orElse(null);
    final String contactEmail = booking == null || booking.getContactInfo() == null ? null
        : booking.getContactInfo().getEmail();
    if (contactEmail == null || !contactEmail.trim().equalsIgnoreCase(email.trim())) {
      return;
    }
    final Instant now = this.clock.instant();
    if (this.tokenRepository.countByBookingIdAndCreatedAtAfter(booking.getId(), now.minus(Duration.ofHours(1)))
        >= MAX_REQUESTS_PER_HOUR) {
      log.warn("Booking lookup rate limited: bookingId={}", booking.getId());
      return;
    }
    final byte[] bytes = new byte[TOKEN_BYTES];
    RANDOM.nextBytes(bytes);
    final String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    final Instant expiresAt = now.plus(TTL);
    this.tokenRepository.save(BookingLookupToken.builder()
        .bookingId(booking.getId()).tokenHash(hash(raw)).expiresAt(expiresAt).build());
    this.events.publishEvent(BookingLookupRequestedEvent.of(now, booking.getId(), booking.getBookingReference(),
        contactEmail, raw, expiresAt));
    log.info("Booking lookup link requested: bookingId={}", booking.getId());
  }

  @Override
  public BookingResponse viewByToken(final String token) {
    final UUID bookingId = this.transactionOperations.execute(status -> {
      final Instant now = this.clock.instant();
      final BookingLookupToken lookup = this.tokenRepository.lockByTokenHash(hash(token))
          .filter(t -> t.getUsedAt() == null && t.getExpiresAt().isAfter(now))
          .orElseThrow(() -> new BusinessException(INVALID));
      lookup.setUsedAt(now);
      this.tokenRepository.save(lookup);
      return lookup.getBookingId();
    });
    log.info("Booking viewed through lookup link: bookingId={}", bookingId);
    return this.bookingService.getBookingForVerifiedGuest(bookingId);
  }

  static String hash(final String raw) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is not available", ex);
    }
  }
}
