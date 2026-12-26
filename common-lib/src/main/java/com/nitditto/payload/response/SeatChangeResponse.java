package com.nitditto.payload.response;

import java.util.UUID;

/**
 * Đổi miễn phí: {@code booking} là đơn sau khi đổi, hai trường còn lại null. Đổi có phụ thu: {@code booking} null,
 * khách mở {@code checkoutUrl} để trả {@code amount}; ghế chỉ đổi sau khi thanh toán xong.
 */
public record SeatChangeResponse(BookingResponse booking, UUID orderId, Double amount, String checkoutUrl) {
}
