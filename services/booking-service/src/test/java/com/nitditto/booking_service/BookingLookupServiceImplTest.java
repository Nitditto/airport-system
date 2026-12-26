package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.nitditto.embeddable.ContactInfo;
import com.nitditto.exception.BusinessException;
import com.nitditto.model.Booking;
import com.nitditto.model.BookingLookupToken;
import com.nitditto.payload.event.BookingLookupRequestedEvent;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.repository.BookingLookupTokenRepository;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingService;
import com.nitditto.service.impl.BookingLookupServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionOperations;

@ExtendWith(MockitoExtension.class)
class BookingLookupServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-26T08:00:00Z");

  @Mock
  private BookingRepository bookingRepository;
  @Mock
  private BookingLookupTokenRepository tokenRepository;
  @Mock
  private BookingService bookingService;
  @Mock
  private ApplicationEventPublisher events;

  private BookingLookupServiceImpl service;
  private Booking booking;

  @BeforeEach
  void setUp() {
    this.service = new BookingLookupServiceImpl(this.bookingRepository, this.tokenRepository, this.bookingService,
        this.events, TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));
    this.booking = new Booking();
    this.booking.setId(UUID.randomUUID());
    this.booking.setBookingReference("BK7QX2A1");
    this.booking.setContactInfo(ContactInfo.builder().email("Lan.Tran@example.com").build());
  }

  @Test
  void requestLink_withMatchingEmail_storesOnlyTheHash_andSendsTheRawToken() {
    when(this.bookingRepository.findByBookingReference("BK7QX2A1")).thenReturn(Optional.of(this.booking));

    this.service.requestLink(" bk7qx2a1 ", "lan.tran@example.com");

    final ArgumentCaptor<BookingLookupToken> saved = ArgumentCaptor.forClass(BookingLookupToken.class);
    verify(this.tokenRepository).save(saved.capture());
    final ArgumentCaptor<BookingLookupRequestedEvent> sent = ArgumentCaptor.forClass(BookingLookupRequestedEvent.class);
    verify(this.events).publishEvent(sent.capture());
    assertThat(saved.getValue().getTokenHash()).hasSize(64).isNotEqualTo(sent.getValue().lookupToken());
    assertThat(sent.getValue().email()).isEqualTo("Lan.Tran@example.com");
    assertThat(sent.getValue().expiresAt()).isEqualTo(NOW.plusSeconds(30 * 60));
    assertThat(sent.getValue().toString()).doesNotContain(sent.getValue().lookupToken());
  }

  @Test
  void requestLink_withWrongEmail_orUnknownReference_doesNothing() {
    when(this.bookingRepository.findByBookingReference("BK7QX2A1")).thenReturn(Optional.of(this.booking));
    when(this.bookingRepository.findByBookingReference("BKNOPE00")).thenReturn(Optional.empty());

    this.service.requestLink("BK7QX2A1", "other@example.com");
    this.service.requestLink("BKNOPE00", "lan.tran@example.com");

    verifyNoInteractions(this.tokenRepository, this.events);
  }

  @Test
  void requestLink_overTheHourlyLimit_doesNothing() {
    when(this.bookingRepository.findByBookingReference("BK7QX2A1")).thenReturn(Optional.of(this.booking));
    when(this.tokenRepository.countByBookingIdAndCreatedAtAfter(this.booking.getId(), NOW.minusSeconds(3600)))
        .thenReturn(3L);

    this.service.requestLink("BK7QX2A1", "lan.tran@example.com");

    verify(this.tokenRepository, never()).save(any());
    verifyNoInteractions(this.events);
  }

  @Test
  void viewByToken_isUsableOnce() {
    final BookingLookupToken token = BookingLookupToken.builder().bookingId(this.booking.getId())
        .expiresAt(NOW.plusSeconds(60)).build();
    when(this.tokenRepository.lockByTokenHash(any())).thenReturn(Optional.of(token));
    final BookingResponse response = new BookingResponse();
    when(this.bookingService.getBookingForVerifiedGuest(this.booking.getId())).thenReturn(response);

    assertThat(this.service.viewByToken("raw")).isSameAs(response);
    assertThat(token.getUsedAt()).isEqualTo(NOW);
    assertThatThrownBy(() -> this.service.viewByToken("raw")).isInstanceOf(BusinessException.class);
  }

  @Test
  void viewByToken_expired_isRejectedWithoutReadingTheBooking() {
    when(this.tokenRepository.lockByTokenHash(any())).thenReturn(Optional.of(BookingLookupToken.builder()
        .bookingId(this.booking.getId()).expiresAt(NOW.minusSeconds(1)).build()));

    assertThatThrownBy(() -> this.service.viewByToken("raw")).isInstanceOf(BusinessException.class);
    verifyNoInteractions(this.bookingService);
  }
}
