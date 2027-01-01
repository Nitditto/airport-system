package com.nitditto.service.impl;

import com.nitditto.enums.AdminRefundMode;
import com.nitditto.event.BookingStatusChangedEvent;
import com.nitditto.enums.UserRole;
import com.nitditto.payload.event.AuditEvent;
import java.time.Clock;
import org.springframework.context.ApplicationEventPublisher;

import com.nitditto.client.AirlineClient;
import com.nitditto.client.AncillaryClient;
import com.nitditto.client.PaymentClient;
import com.nitditto.client.SeatClient;
import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.PaymentGateway;
import com.nitditto.enums.PaymentStatus;
import com.nitditto.exception.BusinessException;
import com.nitditto.exception.ResourceNotFoundException;
import com.nitditto.mapper.BookingEnrichmentContext;
import com.nitditto.mapper.BookingMapper;
import com.nitditto.model.Booking;
import com.nitditto.payload.response.SeatInstanceResponse;
import com.nitditto.payload.request.BookingRequest;
import com.nitditto.payload.request.PassengerRequest;
import com.nitditto.payload.request.PaymentInitiateRequest;
import com.nitditto.payload.request.TripBookingRequest;
import com.nitditto.exception.ForbiddenException;
import com.nitditto.payload.response.AirlineResponse;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.PassengerResponse;
import com.nitditto.payload.response.PaymentInitiateResponse;
import com.nitditto.payload.response.TicketResponse;
import com.nitditto.repository.BookingRepository;
import com.nitditto.repository.spec.BookingSpecs;
import com.nitditto.service.BookingCancellationService;
import com.nitditto.service.BookingConfirmationService;
import com.nitditto.service.BookingCreationService;
import com.nitditto.service.BookingEnrichmentService;
import com.nitditto.service.BookingPriceCalculator;
import com.nitditto.service.BookingRefundService;
import com.nitditto.service.BookingReadAccess;
import com.nitditto.service.AdminBookingFilter;
import com.nitditto.service.BookingService;
import com.nitditto.service.PassengerService;
import com.nitditto.service.PaymentWindow;
import com.nitditto.service.PaymentSettlementService;
import com.nitditto.service.SeatReservationService;
import com.nitditto.service.TicketService;
import com.nitditto.service.integration.BookingTargetResolver;
import com.nitditto.service.integration.BookingTargetResolver.BookingTarget;
import com.nitditto.service.integration.FareIntegrationService;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
// Không dùng mặc định readOnly của §11: mọi method public ở đây điều phối qua HTTP (enrichment, reconcile, payment).
// Bọc transaction ngoài sẽ giữ DB connection suốt các lời gọi đó; mỗi bước ghi đã có transaction ngắn riêng.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class BookingServiceImpl implements BookingService {

    private static final Set<BookingStatus> DELETABLE_STATUSES = EnumSet.of(BookingStatus.CANCELLED,
            BookingStatus.EXPIRED);

    private final BookingRepository bookingRepository;
    private final PassengerService passengerService;
    private final TicketService ticketService;
    private final BookingTargetResolver bookingTargetResolver;
    private final SeatClient seatClient;
    private final AncillaryClient ancillaryClient;
    private final PaymentClient paymentClient;
    private final FareIntegrationService fareIntegrationService;
    private final AirlineClient airlineClient;
    private final SeatReservationService seatReservationService;
    private final BookingEnrichmentService bookingEnrichmentService;
    private final BookingConfirmationService bookingConfirmationService;
    private final PaymentWindow paymentWindow;
    private final PaymentSettlementService paymentSettlementService;
    private final BookingCreationService bookingCreationService;
    private final BookingRefundService bookingRefundService;
    private final BookingCancellationService bookingCancellationService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    /**
     * Điều phối đặt vé qua nhiều service — cố ý KHÔNG chạy trong transaction (repository-transactions.md): không giữ DB connection
     * trong lúc gọi HTTP, và payment chỉ được tạo SAU KHI booking đã commit.
     *
     * <ol>
     *   <li>Đọc dữ liệu từ service khác (chuyến bay, giá) — chưa ghi gì.</li>
     *   <li>Giữ ghế — ghế đã bị giữ/đặt thì dừng, chưa tạo gì.</li>
     *   <li>Ghi booking + hành khách + vé trong transaction riêng ({@link BookingCreationService}).
     *       Lỗi (kể cả lỗi lúc commit) → nhả ghế.</li>
     *   <li>Khởi tạo thanh toán. Lỗi → huỷ booking PENDING vừa tạo và nhả ghế.</li>
     * </ol>
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PaymentInitiateResponse createBooking(final BookingRequest request, final UUID userId) {
        final List<UUID> seatInstanceIds = request.getPassengers().stream()
                .map(PassengerRequest::getSeatInstanceId)
                .collect(Collectors.toList());
        if (seatInstanceIds.stream().distinct().count() != seatInstanceIds.size()) {
            throw new BusinessException("Each passenger must be assigned a different seat");
        }

        // Đối chiếu flight instance / fare với flightId trước mọi thứ khác; ghế được seat-service kiểm lúc giữ.
        final BookingTarget target = this.bookingTargetResolver.resolve(request);
        final double totalPrice = this.calculateTotalPrice(request, target, seatInstanceIds);

        this.seatReservationService.hold(userId, seatInstanceIds, target);
        final Booking booking;
        try {
            booking = this.bookingCreationService.createPending(request, userId, target, seatInstanceIds);
        } catch (final RuntimeException ex) {
            this.seatReservationService.releaseQuietly(userId, seatInstanceIds);
            throw ex;
        }

        try {
            return this.initiatePayment(request.getPaymentGateway(), userId, booking, totalPrice);
        } catch (final RuntimeException ex) {
            log.error("Payment initiation failed for booking {}; abandoning it", booking.getBookingReference(), ex);
            this.abandonQuietly(booking);
            this.seatReservationService.releaseQuietly(userId, seatInstanceIds);
            throw ex;
        }
    }

    /**
     * Như {@link #createBooking} cho cả hành trình: kiểm và tính giá từng chặng, giữ ghế mọi chặng, ghi mọi chặng trong
     * một transaction, rồi tạo MỘT thanh toán trên chặng đầu cho tổng giá. Bước nào lỗi thì trả ghế mọi chặng đã giữ.
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PaymentInitiateResponse createTrip(final TripBookingRequest request, final UUID userId) {
        final List<BookingRequest> legRequests = request.toBookingRequests();
        if (legRequests.stream().map(r -> r.getPassengers().size()).distinct().count() != 1) {
            throw new BusinessException("Every flight of a trip must carry the same passengers");
        }
        if (legRequests.stream().map(BookingRequest::getFlightInstanceId).distinct().count() != legRequests.size()) {
            throw new BusinessException("A flight cannot appear twice in a trip");
        }
        // shortcut: kiểm và tính giá từng chặng nối tiếp (tối đa 4 chặng, vài lời gọi mỗi chặng); gom lô khi cho phép nhiều chặng hơn.
        final List<BookingCreationService.TripLeg> legs = new ArrayList<>(legRequests.size());
        for (final BookingRequest leg : legRequests) {
            final List<UUID> seats = leg.getPassengers().stream().map(PassengerRequest::getSeatInstanceId).toList();
            if (seats.stream().distinct().count() != seats.size()) {
                throw new BusinessException("Each passenger must be assigned a different seat");
            }
            final BookingTarget target = this.bookingTargetResolver.resolve(leg);
            legs.add(new BookingCreationService.TripLeg(leg, target, seats,
                    this.calculateTotalPrice(leg, target, seats)));
        }

        final List<BookingCreationService.TripLeg> held = new ArrayList<>(legs.size());
        final List<Booking> bookings;
        try {
            for (final BookingCreationService.TripLeg leg : legs) {
                this.seatReservationService.hold(userId, leg.seatInstanceIds(), leg.target());
                held.add(leg);
            }
            bookings = this.bookingCreationService.createPendingTrip(legs, userId);
        } catch (final RuntimeException ex) {
            held.forEach(leg -> this.seatReservationService.releaseQuietly(userId, leg.seatInstanceIds()));
            throw ex;
        }

        final double total = legs.stream().mapToDouble(BookingCreationService.TripLeg::amount).sum();
        try {
            return this.initiatePayment(request.getPaymentGateway(), userId, bookings.get(0), total);
        } catch (final RuntimeException ex) {
            log.error("Payment initiation failed for trip {}; abandoning it", bookings.get(0).getTripId(), ex);
            bookings.forEach(this::abandonQuietly);
            held.forEach(leg -> this.seatReservationService.releaseQuietly(userId, leg.seatInstanceIds()));
            throw ex;
        }
    }

    private double calculateTotalPrice(final BookingRequest request, final BookingTarget target,
            final List<UUID> seatInstanceIds) {
        // Id lặp lại khi nhiều khách chọn cùng món: ancillary-service tính theo từng lần xuất hiện.
        final List<UUID> ancillaryIds = chosenByPassengers(request, PassengerRequest::getAncillaryIds);
        final List<UUID> mealIds = chosenByPassengers(request, PassengerRequest::getMealIds);
        final Double farePerPassenger = this.fareIntegrationService.farePerPassenger(target.fare());
        final Double seatPrice = this.seatClient.calculateSeatPrice(seatInstanceIds);
        final Double ancillaryPrice = this.ancillaryClient.calculateAncillariesPrice(ancillaryIds).getData();
        final Double mealPrice = this.ancillaryClient.calculateMealPrice(mealIds).getData();
        return BookingPriceCalculator.total(farePerPassenger, request.getPassengers().size(), seatPrice,
                ancillaryPrice, mealPrice);
    }

    private static List<UUID> chosenByPassengers(final BookingRequest request,
            final Function<PassengerRequest, List<UUID>> choice) {
        final List<UUID> all = new ArrayList<>();
        for (final PassengerRequest passenger : request.getPassengers()) {
            final List<UUID> chosen = Objects.requireNonNullElse(choice.apply(passenger), List.of());
            if (chosen.stream().distinct().count() != chosen.size()) {
                throw new BusinessException("Each passenger can choose a meal or extra only once");
            }
            all.addAll(chosen);
        }
        return all;
    }

    // gateway bắt buộc trong request (@NotNull) nên không tự mặc định cổng thanh toán.
    private PaymentInitiateResponse initiatePayment(final PaymentGateway gateway, final UUID userId,
            final Booking booking, final double totalPrice) {
        final PaymentInitiateRequest paymentInitiateRequest = PaymentInitiateRequest.builder()
                .userId(userId)
                .bookingId(booking.getId())
                .amount(totalPrice)
                .paymentGateway(gateway)
                .description("Payment for booking ID : " + booking.getBookingReference())
                // link thanh toán hết hạn đúng lúc booking hết hạn: không trả được sau khi booking đã mất hiệu lực
                .expiresAt(this.paymentWindow.expiresAt(booking))
                .build();
        return this.paymentClient.initiatePayment(paymentInitiateRequest).getBody().getData();
    }

    // Bắt lỗi ở đây (ngoài proxy) chứ không trong method @Transactional: lỗi commit chỉ lộ ra sau khi method trả về.
    private void abandonQuietly(final Booking booking) {
        try {
            this.bookingCreationService.abandonPending(booking.getId());
        } catch (final RuntimeException ex) {
            log.warn("Could not abandon booking {} (it will expire after the payment window): {}",
                    booking.getBookingReference(), ex.getMessage());
        }
    }

    @Override
    public BookingResponse getBookingById(final UUID id, final UUID requesterUserId, final boolean requesterIsAdmin) {
        final Booking booking = this.findBooking(id);
        BookingReadAccess.require(booking, requesterUserId, requesterIsAdmin,
                () -> this.airlineIdOwnedBy(requesterUserId));
        return convertToBookingResponses(List.of(booking)).get(0);
    }

    @Override
    public BookingResponse getBookingForVerifiedGuest(final UUID id) {
        return convertToBookingResponses(List.of(this.findBooking(id))).get(0);
    }

    private Booking findBooking(final UUID id) {
        return this.bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));
    }

    // Hãng bay mà user là chủ sở hữu; null nếu user không phải chủ hãng nào (airline-core trả 404). Lỗi khác (service
    // down...) để nổi lên thành 5xx: không "đoán" quyền khi không xác minh được.
    private UUID airlineIdOwnedBy(final UUID userId) {
        try {
            final AirlineResponse airline = this.airlineClient.getAirlineByOwner(userId).getData();
            return airline != null ? airline.getId() : null;
        } catch (final FeignException.NotFound ex) {
            return null;
        }
    }

    @Override
    public BookingResponse confirmPayment(final UUID id) {
        // Chạy trong transaction riêng và commit trước khi đọc lại, nên bản đọc bên dưới thấy trạng thái mới.
        this.paymentSettlementService.settle(id);
        // Lệnh nội bộ (payment-service gọi qua Eureka, gateway chỉ cho ADMIN): không kiểm tra chủ booking ở đây.
        // id của đơn đổi ghế không phải booking: trả null, payment-service không dùng nội dung trả về.
        return this.bookingRepository.findById(id).map(b -> convertToBookingResponses(List.of(b)).get(0)).orElse(null);
    }

    @Override
    public Page<BookingResponse> getAllBookingsByAirline(final UUID userId, final String search,
            final BookingStatus status, final UUID flightInstanceId, final Pageable pageable) {

        // Owner chưa có hãng (airline-core trả 404 / data null) -> 403 rõ ràng, thay vì NPE hoặc lỗi Feign thành 5xx.
        final UUID airlineId = this.airlineIdOwnedBy(userId);
        if (airlineId == null) {
            throw new ForbiddenException("You do not own an airline");
        }

        final Specification<Booking> spec = Specification
                .where(BookingSpecs.airlineId(airlineId))
                .and(BookingSpecs.status(status))
                .and(BookingSpecs.flightInstanceId(flightInstanceId))
                .and(BookingSpecs.search(search));
        return mapPageToResponses(this.bookingRepository.findAll(spec, pageable));
    }

    // Không phân trang: số booking đã xác nhận của một suất bay bị chặn bởi số ghế của máy bay.
    @Override
    public List<BookingResponse> getFlightManifest(final UUID userId, final UUID flightInstanceId) {
        final UUID airlineId = this.airlineIdOwnedBy(userId);
        if (airlineId == null) {
            throw new ForbiddenException("You do not own an airline");
        }
        final Specification<Booking> spec = Specification
                .where(BookingSpecs.airlineId(airlineId))
                .and(BookingSpecs.status(BookingStatus.CONFIRMED))
                .and(BookingSpecs.flightInstanceId(flightInstanceId));
        return convertToBookingResponses(this.bookingRepository.findAll(spec, Sort.by("createdAt")));
    }

    @Override
    public Page<BookingResponse> getBookingsByUser(final UUID userId, final Pageable pageable) {
        return mapPageToResponses(this.bookingRepository.findByUserId(userId, pageable));
    }

    @Override
    public Page<BookingResponse> searchForAdmin(final AdminBookingFilter filter, final Pageable pageable) {
        return mapPageToResponses(this.bookingRepository.findAll(BookingSpecs.forAdmin(filter), pageable));
    }

    /**
     * Huỷ booking — cố ý KHÔNG chạy trong transaction (repository-transactions.md): có lời gọi HTTP sang pricing/flight/payment/seat.
     *
     * <ol>
     *   <li>Booking đã xác nhận (đã trả tiền): quyết định số hoàn theo chính sách và nhờ payment-service ghi nhận hoàn
     *       tiền TRƯỚC khi huỷ. Không ghi nhận được → lỗi, booking giữ nguyên, người dùng thử lại (yêu cầu hoàn là
     *       idempotent). Vé không đủ điều kiện hoàn thì vẫn huỷ, hoàn 0.</li>
     *   <li>Đổi trạng thái CANCELLED + huỷ vé trong transaction riêng ({@link BookingCancellationService}).</li>
     *   <li>Nhả ghế (HTTP, lỗi chỉ ghi log: ghế tự hết hạn giữ).</li>
     * </ol>
     * Huỷ lần hai trên booking đã huỷ không làm gì thêm (không hoàn lần hai).
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public BookingResponse cancelBooking(final UUID id, final UUID requesterUserId) {
        final Booking booking = this.bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));
        requireOwner(booking, requesterUserId, "cancel");
        if (booking.getTripId() != null) {
            return this.cancelTrip(booking, legs -> {
                if (legs.stream().anyMatch(leg -> this.ticketService.hasBoardedTicket(leg.getId()))) {
                    throw new BusinessException("A passenger of this trip has already boarded");
                }
                return this.bookingRefundService.refundTripForCancellation(legs, requesterUserId);
            });
        }
        if (this.ticketService.hasBoardedTicket(id)) {
            throw new BusinessException("A passenger of this booking has already boarded");
        }
        final BookingStatus previous = booking.getBookingStatus();
        if (previous == BookingStatus.CANCELLED) {
            return convertToBookingResponses(List.of(booking)).get(0);
        }

        final BookingRefundService.Outcome refund = previous == BookingStatus.CONFIRMED
                ? this.bookingRefundService.refundForCancellation(booking, requesterUserId)
                : BookingRefundService.Outcome.notApplicable();

        return this.finishCancellation(booking, previous, refund);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public BookingResponse cancelByAdmin(final UUID id, final AdminRefundMode refundMode, final String reason,
            final UUID actorId) {
        final Booking booking = this.bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));
        final BookingStatus previous = booking.getBookingStatus();
        if (previous == BookingStatus.CANCELLED) {
            return convertToBookingResponses(List.of(booking)).get(0);
        }
        final BookingResponse response = booking.getTripId() != null
                ? this.cancelTrip(booking, legs -> this.bookingRefundService.refundTripForAdminCancellation(legs,
                        refundMode, reason, actorId))
                : this.finishCancellation(booking, previous, previous == BookingStatus.CONFIRMED
                        ? this.bookingRefundService.refundForAdminCancellation(booking, refundMode, reason, actorId)
                        : BookingRefundService.Outcome.notApplicable());
        final Map<String, String> detail = new HashMap<>();
        detail.put("bookingReference", booking.getBookingReference());
        detail.put("previousStatus", previous.name());
        detail.put("refundMode", refundMode.name());
        detail.put("reason", reason);
        detail.put("refundAmount", String.valueOf(response.getRefundAmount()));
        detail.put("refundStatus", String.valueOf(response.getRefundStatus()));
        this.eventPublisher.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
                "BOOKING_CANCELLED_BY_ADMIN", "BOOKING", id, booking.getAirlineId(), detail));
        return response;
    }

    @Override
    @Transactional
    public void resendTicketByAdmin(final UUID id, final UUID actorId) {
        final Booking booking = this.bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));
        if (booking.getBookingStatus() != BookingStatus.CONFIRMED) {
            throw new BusinessException("Only confirmed bookings have a ticket to resend");
        }
        // Relay bỏ qua (SKIPPED) dòng không có email; báo lỗi ngay thay vì để admin tưởng đã gửi.
        if (booking.getContactInfo() == null || booking.getContactInfo().getEmail() == null
                || booking.getContactInfo().getEmail().isBlank()) {
            throw new BusinessException("Booking has no contact email");
        }
        this.eventPublisher.publishEvent(new BookingStatusChangedEvent(id, BookingStatus.CONFIRMED));
        this.eventPublisher.publishEvent(AuditEvent.of(this.clock.instant(), actorId, UserRole.ROLE_SYSTEM_ADMIN,
                "BOOKING_TICKET_RESENT", "BOOKING", id, booking.getAirlineId(),
                Map.of("bookingReference", booking.getBookingReference())));
    }

    /**
     * Huỷ một chặng là huỷ cả hành trình: payment là chung và payment-service chỉ nhận một lần hoàn cho mỗi payment.
     * {@code refunder} chỉ chạy khi hành trình đã trả tiền; khoản hoàn ghi trên chặng đầu, các chặng khác hoàn 0.
     */
    private BookingResponse cancelTrip(final Booking requested,
            final Function<List<Booking>, BookingRefundService.Outcome> refunder) {
        final List<Booking> legs = this.bookingRepository.findByTripIdIn(List.of(requested.getTripId()));
        final Booking lead = legs.stream().filter(b -> b.getPaymentBookingId() == null).findFirst()
                .orElse(requested);
        final BookingRefundService.Outcome refund = lead.getBookingStatus() == BookingStatus.CONFIRMED
                ? refunder.apply(legs)
                : BookingRefundService.Outcome.notApplicable();
        for (final Booking leg : legs) {
            if (leg.getBookingStatus() == BookingStatus.CANCELLED) {
                continue;
            }
            this.bookingCancellationService.markCancelled(leg.getId(),
                    leg.getId().equals(lead.getId()) ? refund : BookingRefundService.Outcome.notApplicable());
            this.releaseSeatsOf(leg, leg.getBookingStatus());
        }
        final BookingResponse response = convertToBookingResponses(List.of(this.findBooking(requested.getId()))).get(0);
        response.setRefundAmount(refund.amount());
        response.setRefundStatus(refund.status());
        response.setRefundNote(refund.note());
        return response;
    }

    private BookingResponse finishCancellation(final Booking booking, final BookingStatus previous,
            final BookingRefundService.Outcome refund) {
        final Booking updated = this.bookingCancellationService.markCancelled(booking.getId(), refund);
        this.releaseSeatsOf(booking, previous);

        final BookingResponse response = convertToBookingResponses(List.of(updated)).get(0);
        response.setRefundAmount(refund.amount());
        response.setRefundStatus(refund.status());
        response.setRefundNote(refund.note());
        return response;
    }

    // Đơn đã xác nhận: ghế đã bán nên phải trả về trống. Đơn còn PENDING: chỉ nhả hold của chính người đặt (ghế có thể
    // đã được người khác giữ sau khi hold hết hạn, không được đụng vào).
    private void releaseSeatsOf(final Booking booking, final BookingStatus previous) {
        if (booking.getSeatInstanceIds() == null || booking.getSeatInstanceIds().isEmpty()) {
            return;
        }
        if (previous == BookingStatus.CONFIRMED) {
            this.seatReservationService.freeQuietly(booking.getSeatInstanceIds());
        } else {
            this.seatReservationService.releaseQuietly(booking.getUserId(), booking.getSeatInstanceIds());
        }
    }

    @Override
    @Transactional
    public void deleteBooking(final UUID id, final UUID requesterUserId) {
        final Booking booking = this.bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));
        requireOwner(booking, requesterUserId, "delete");
        // Chỉ dọn booking đã kết thúc. CONFIRMED (đã trả tiền) / PENDING (link thanh toán còn sống): xoá cứng sẽ bỏ lại
        // payment không có booking để hoàn và ghế kẹt BOOKED/hold -> phải đi qua cancelBooking (hoàn tiền + nhả ghế).
        if (!DELETABLE_STATUSES.contains(booking.getBookingStatus())) {
            throw new BusinessException("Only cancelled or expired bookings can be deleted; cancel the booking first");
        }

        // Không còn cascade -> xoá con trước, cha sau, cùng 1 transaction.
        this.ticketService.deleteTicketsForBooking(id);
        this.passengerService.deletePassengersForBooking(id);
        this.bookingRepository.deleteById(id);
    }

    private void requireOwner(final Booking booking, final UUID requesterUserId, final String action) {
        if (!booking.getUserId().equals(requesterUserId)) {
            throw new BusinessException("You are not allowed to " + action + " this booking");
        }
    }

    private Page<BookingResponse> mapPageToResponses(final Page<Booking> page) {
        final List<BookingResponse> responses = convertToBookingResponses(page.getContent());
        return new PageImpl<>(responses, page.getPageable(), page.getTotalElements());
    }

    // Công thức batch-load chuẩn: gom distinct id -> 1 lời gọi/query IN cho mỗi loại dữ liệu -> Map -> ghép trong bộ nhớ.
    // Số lời gọi là hằng số theo số loại dữ liệu, không phụ thuộc số booking.
    private List<BookingResponse> convertToBookingResponses(final List<Booking> bookings) {
        if (bookings.isEmpty()) {
            return List.of();
        }
        final List<UUID> bookingIds = bookings.stream().map(Booking::getId).distinct().toList();

        final Map<UUID, List<PassengerResponse>> passengersByBookingId = this.passengerService
                .findByBookingIds(bookingIds);
        final Map<UUID, List<TicketResponse>> ticketsByBookingId = this.ticketService.findByBookingIds(bookingIds);
        for (final Booking booking : bookings) {
            enrichTickets(ticketsByBookingId.getOrDefault(booking.getId(), List.of()), booking,
                    passengersByBookingId.getOrDefault(booking.getId(), List.of()));
        }

        final Map<UUID, BookingEnrichmentContext> contexts = this.bookingEnrichmentService
                .load(bookings, passengersByBookingId, ticketsByBookingId);

        final List<BookingResponse> responses = new ArrayList<>(bookings.size());
        for (final Booking booking : bookings) {
            final BookingEnrichmentContext context = contexts.get(booking.getId());
            fillTicketSeats(ticketsByBookingId.getOrDefault(booking.getId(), List.of()), context);
            this.reconcile(booking, context);
            responses.add(BookingMapper.toResponse(booking, context));
        }
        return responses;
    }

    // Tự chữa cho đơn còn PENDING: đã có thanh toán SUCCESS mà chưa được xác nhận (webhook từ payment-service bị lỡ,
    // hoặc đơn cũ trước khi có webhook) thì xác nhận ngay; quá hạn thanh toán thì chuyển EXPIRED. Việc ghi nằm trong
    // transaction riêng của BookingConfirmationService; ở đây chỉ cập nhật trạng thái để response phản ánh đúng.
    private void reconcile(final Booking booking, final BookingEnrichmentContext context) {
        if (booking.getBookingStatus() != BookingStatus.PENDING) {
            return;
        }
        final boolean paid = context.payment() != null
                && context.payment().getPaymentStatus() == PaymentStatus.SUCCESS;
        // Chưa trả và còn hạn: không có gì để chữa. Bỏ qua để trang danh sách không khoá hàng + gọi payment-service
        // cho từng booking PENDING còn hạn.
        if (!paid && !this.paymentWindow.hasExpired(booking)) {
            return;
        }
        try {
            final BookingStatus status = paid
                    ? this.paymentSettlementService.settle(booking.getId())
                    : this.bookingConfirmationService.expireIfStale(booking.getId());
            booking.setBookingStatus(status);
        } catch (final RuntimeException ex) {
            log.warn("Could not reconcile booking {}: {}", booking.getBookingReference(), ex.getMessage());
        }
    }

    private static void fillTicketSeats(final List<TicketResponse> tickets, final BookingEnrichmentContext context) {
        if (context == null || context.seatInstances() == null) {
            return;
        }
        final Map<UUID, SeatInstanceResponse> seatById = context.seatInstances().stream()
                .collect(Collectors.toMap(SeatInstanceResponse::getId, Function.identity(), (a, b) -> a));
        for (final TicketResponse ticket : tickets) {
            final SeatInstanceResponse seat = ticket.getSeatInstanceId() == null ? null
                    : seatById.get(ticket.getSeatInstanceId());
            if (seat != null && seat.getSeat() != null) {
                ticket.setSeatNumber(seat.getSeat().getSeatNumber());
            }
        }
    }

    // TicketMapper không được phép tự đi lấy Booking/Passenger (rule NO-JPA-relationship kéo theo mapper thuần không
    // traversal) -> điền field phẳng denormalized ở đây, nơi đã có sẵn cả Booking lẫn danh sách Passenger tương ứng.
    private List<TicketResponse> enrichTickets(final List<TicketResponse> tickets, final Booking booking,
            final List<PassengerResponse> passengers) {
        final Map<UUID, PassengerResponse> passengerById = passengers.stream()
                .collect(Collectors.toMap(PassengerResponse::getId, Function.identity()));
        for (final TicketResponse ticket : tickets) {
            ticket.setBookingReference(booking.getBookingReference());
            final PassengerResponse passenger = passengerById.get(ticket.getPassengerId());
            if (passenger != null) {
                ticket.setPassengerFirstName(passenger.getFirstName());
                ticket.setPassengerLastName(passenger.getLastName());
                ticket.setPassengerEmail(passenger.getEmail());
            }
        }
        return tickets;
    }
}
