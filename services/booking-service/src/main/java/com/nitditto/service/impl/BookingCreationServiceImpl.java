package com.nitditto.service.impl;

import com.nitditto.enums.BookingStatus;
import com.nitditto.mapper.BookingMapper;
import com.nitditto.model.Booking;
import com.nitditto.payload.request.BookingRequest;
import com.nitditto.payload.response.FareRulesResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.service.BookingCreationService;
import com.nitditto.service.PassengerService;
import com.nitditto.service.TicketService;
import com.nitditto.service.integration.BookingTargetResolver.BookingTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookingCreationServiceImpl implements BookingCreationService {

  private final BookingRepository bookingRepository;
  private final PassengerService passengerService;
  private final TicketService ticketService;

  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public Booking createPending(final BookingRequest request, final UUID userId, final BookingTarget target,
      final List<UUID> seatInstanceIds) {
    return this.persist(request, userId, target, seatInstanceIds, null);
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public List<Booking> createPendingTrip(final List<TripLeg> legs, final UUID userId) {
    final UUID tripId = UUID.randomUUID();
    final List<Booking> saved = new ArrayList<>(legs.size());
    for (final TripLeg leg : legs) {
      saved.add(this.persist(leg.request(), userId, leg.target(), leg.seatInstanceIds(), booking -> {
        booking.setTripId(tripId);
        booking.setPaymentBookingId(saved.isEmpty() ? null : saved.get(0).getId());
        booking.setTotalAmount(leg.amount());
      }));
    }
    return saved;
  }

  private Booking persist(final BookingRequest request, final UUID userId, final BookingTarget target,
      final List<UUID> seatInstanceIds, final Consumer<Booking> tripFields) {
    final Booking booking = BookingMapper.toEntity(request, userId, this.generateBookingReference(), seatInstanceIds);
    booking.setAirlineId(target.airlineId());
    snapshotRefundRules(booking, target.fare() == null ? null : target.fare().getFareRules());
    if (tripFields != null) {
      tripFields.accept(booking);
    }
    final Booking saved = this.bookingRepository.saveAndFlush(booking);

    // createPassengers giữ thứ tự request, seatInstanceIds lấy cùng thứ tự từ request.getPassengers().
    this.ticketService.generateTicketsForBooking(saved.getId(),
        this.passengerService.createPassengers(request.getPassengers(), saved.getId(), userId), seatInstanceIds);

    log.info("Created pending booking {} (id={}) for user {}", saved.getBookingReference(), saved.getId(), userId);
    return saved;
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void abandonPending(final UUID bookingId) {
    // Khoá dòng để không chạy song song với confirmPayment của cùng booking.
    final Booking booking = this.bookingRepository.findByIdForUpdate(bookingId).orElse(null);
    if (booking == null || booking.getBookingStatus() != BookingStatus.PENDING) {
      return;
    }
    booking.setBookingStatus(BookingStatus.CANCELLED);
    this.bookingRepository.save(booking);
    this.ticketService.cancelTicketsForBooking(bookingId);
    log.info("Abandoned pending booking {} because payment could not be initiated", bookingId);
  }

  private static void snapshotRefundRules(final Booking booking, final FareRulesResponse rules) {
    // Fare không có rules thì RefundPolicy coi là không hoàn; chốt false để giữ đúng kết quả đó.
    booking.setFareRefundable(rules != null && Boolean.TRUE.equals(rules.getIsRefundable()));
    if (rules != null) {
      booking.setFareCancellationFee(rules.getCancellationFee());
      booking.setFareRefundDeadlineDays(rules.getRefundDeadlineDays());
    }
  }

  private String generateBookingReference() {
    String bookingReference;
    do {
      bookingReference = "BK" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    } while (this.bookingRepository.existsByBookingReference(bookingReference));
    return bookingReference;
  }
}
