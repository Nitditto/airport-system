package com.nitditto.exception;

/** Gửi email thất bại (SMTP lỗi/không với tới). Ném ra để Kafka error handler thử lại. */
public class NotificationDeliveryException extends RuntimeException {

  public NotificationDeliveryException(final String message, final Throwable cause) {
    super(message, cause);
  }
}
