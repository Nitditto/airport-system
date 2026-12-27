package com.nitditto.service;

import com.nitditto.enums.AdminRefundMode;

import com.nitditto.enums.BookingStatus;
import com.nitditto.payload.request.BookingRequest;
import com.nitditto.payload.request.TripBookingRequest;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.PaymentInitiateResponse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

public interface BookingService {

    PaymentInitiateResponse createTrip(TripBookingRequest request, UUID userId);

    PaymentInitiateResponse createBooking(BookingRequest request, UUID userId);

    /**
     * Xem một booking. Chỉ chính chủ booking, chủ hãng bay sở hữu booking đó, hoặc admin được đọc; người khác nhận
     * {@code ForbiddenException} (403). Tránh IDOR: id booking không phải bí mật.
     */
    BookingResponse getBookingById(UUID id, UUID requesterUserId, boolean requesterIsAdmin);

    /** Không kiểm quyền: chỉ gọi sau khi đã xác minh link tra cứu của khách (BookingLookupService). */
    BookingResponse getBookingForVerifiedGuest(UUID id);

    /** Xác nhận booking sau khi thanh toán thành công (payment-service gọi); idempotent, tự kiểm tra lại thanh toán. */
    BookingResponse confirmPayment(UUID id);

    List<BookingResponse> getFlightManifest(UUID userId, UUID flightInstanceId);

    Page<BookingResponse> getAllBookingsByAirline(UUID userId, String search, BookingStatus status,
            UUID flightInstanceId, Pageable pageable);

    Page<BookingResponse> getBookingsByUser(UUID userId, Pageable pageable);

    Page<BookingResponse> searchForAdmin(AdminBookingFilter filter, Pageable pageable);

    BookingResponse cancelBooking(UUID id, UUID requesterUserId);

    /**
     * Admin huỷ booking bất kỳ với cách hoàn do admin chọn; cùng thứ tự an toàn như {@link #cancelBooking} (ghi nhận hoàn
     * tiền trước, huỷ sau, nhả ghế cuối). Booking đã huỷ: trả nguyên trạng, không hoàn và không ghi nhật ký lần hai.
     */
    BookingResponse cancelByAdmin(UUID id, AdminRefundMode refundMode, String reason, UUID actorId);

    /** Admin gửi lại email vé điện tử: ghi thêm một dòng outbox CONFIRMED (eventId mới). Chỉ cho booking CONFIRMED. */
    void resendTicketByAdmin(UUID id, UUID actorId);

    void deleteBooking(UUID id, UUID requesterUserId);
}
