package com.nitditto.service;

import com.nitditto.enums.BookingStatus;
import com.nitditto.payload.request.BookingRequest;
import com.nitditto.payload.response.BookingResponse;
import com.nitditto.payload.response.PaymentInitiateResponse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface BookingService {

    PaymentInitiateResponse createBooking(BookingRequest request, UUID userId);

    /**
     * Xem một booking. Chỉ chính chủ booking, chủ hãng bay sở hữu booking đó, hoặc admin được đọc; người khác nhận
     * {@code ForbiddenException} (403). Tránh IDOR: id booking không phải bí mật.
     */
    BookingResponse getBookingById(UUID id, UUID requesterUserId, boolean requesterIsAdmin);

    /** Xác nhận booking sau khi thanh toán thành công (payment-service gọi); idempotent, tự kiểm tra lại thanh toán. */
    BookingResponse confirmPayment(UUID id);

    Page<BookingResponse> getAllBookingsByAirline(UUID userId, String search, BookingStatus status,
            UUID flightInstanceId, Pageable pageable);

    Page<BookingResponse> getBookingsByUser(UUID userId, Pageable pageable);

    Page<BookingResponse> searchForAdmin(AdminBookingFilter filter, Pageable pageable);

    BookingResponse cancelBooking(UUID id, UUID requesterUserId);

    void deleteBooking(UUID id, UUID requesterUserId);
}
