package com.nitditto.service;

import com.nitditto.payload.response.BookingResponse;

/** Khách xem booking không cần đăng nhập: mã booking + email liên hệ nhận một link dùng một lần qua email. */
public interface BookingLookupService {

  /** Luôn im lặng dù mã hay email sai hoặc vượt giới hạn: kết quả không cho dò booking của người khác. */
  void requestLink(String bookingReference, String email);

  /** Dùng link: hợp lệ thì đánh dấu đã dùng và trả booking, không thì BusinessException với một message chung. */
  BookingResponse viewByToken(String token);
}
