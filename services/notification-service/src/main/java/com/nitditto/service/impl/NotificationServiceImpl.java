package com.nitditto.service.impl;

import com.nitditto.enums.RefundStatus;
import com.nitditto.exception.NotificationDeliveryException;
import com.nitditto.model.Notification;
import com.nitditto.model.NotificationType;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.service.NotificationRecordService;
import com.nitditto.service.NotificationService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

/**
 * Điều phối: ghi bản ghi (transaction ngắn) → dựng HTML → gửi SMTP ngoài transaction → đánh dấu kết quả.
 * Không mở transaction quanh lời gọi SMTP để không giữ kết nối DB trong lúc chờ mail server.
 */
@Slf4j
@Service
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class NotificationServiceImpl implements NotificationService {

  private static final Locale VI = Locale.forLanguageTag("vi-VN");
  private static final DateTimeFormatter DEPARTURE_FORMAT = DateTimeFormatter.ofPattern("HH:mm, dd/MM/yyyy");

  private record Copy(String subject, String headline, String message) {
  }

  private static final Map<NotificationType, Copy> COPY = Map.of(
      NotificationType.BOOKING_CONFIRMED, new Copy("Xác nhận đặt vé %s", "Đặt vé thành công",
          "Thanh toán đã hoàn tất và vé của bạn đã được xuất."),
      NotificationType.BOOKING_CANCELLED, new Copy("Đặt chỗ %s đã được huỷ", "Đặt chỗ đã được huỷ",
          "Đặt chỗ của bạn đã được huỷ và vé không còn giá trị sử dụng."),
      NotificationType.BOOKING_EXPIRED, new Copy("Đặt chỗ %s đã hết hạn thanh toán", "Đặt chỗ đã hết hạn",
          "Đặt chỗ chưa được thanh toán trong thời gian giữ chỗ nên ghế đã được trả lại."));

  private final NotificationRecordService recordService;
  private final JavaMailSender mailSender;
  private final TemplateEngine templateEngine;
  private final String from;

  public NotificationServiceImpl(final NotificationRecordService recordService, final JavaMailSender mailSender,
      final TemplateEngine templateEngine, @Value("${app.mail.from}") final String from) {
    this.recordService = recordService;
    this.mailSender = mailSender;
    this.templateEngine = templateEngine;
    this.from = from;
  }

  @Override
  public void notifyBooking(final BookingReservationEvent event, final NotificationType type) {
    final Copy copy = COPY.get(type);
    final String subject = String.format(copy.subject(), event.bookingReference());
    final Optional<Notification> started = this.recordService.begin(event, type, subject);
    if (started.isEmpty()) {
      log.info("Skip duplicate notification eventId={} bookingId={} type={}", event.eventId(), event.bookingId(), type);
      return;
    }
    final Notification notification = started.get();
    try {
      this.send(event.contactEmail(), subject, this.render(event, type, copy));
      this.recordService.markSent(notification.getId());
      log.info("Sent notification eventId={} bookingId={} type={}", event.eventId(), event.bookingId(), type);
    } catch (final MailException | MessagingException ex) {
      this.recordService.markFailed(notification.getId(), ex.getMessage());
      log.warn("Notification failed eventId={} bookingId={} type={} attempt={}: {}", event.eventId(),
          event.bookingId(), type, notification.getAttempts(), ex.getMessage());
      throw new NotificationDeliveryException("Could not send notification " + event.eventId(), ex);
    }
  }

  private String render(final BookingReservationEvent event, final NotificationType type, final Copy copy) {
    final Context context = new Context(VI);
    context.setVariable("headline", copy.headline());
    context.setVariable("message", copy.message());
    context.setVariable("bookingReference", event.bookingReference());
    context.setVariable("flightNumber", event.flightNumber());
    context.setVariable("originCode", event.originCode());
    context.setVariable("destinationCode", event.destinationCode());
    context.setVariable("departure",
        event.departureTime() == null ? null : event.departureTime().format(DEPARTURE_FORMAT));
    final boolean cancelled = type == NotificationType.BOOKING_CANCELLED;
    // Chỉ hiện số đã trả khi thật sự đã thanh toán: đơn hết hạn hoặc huỷ trước khi trả thì không có khoản nào.
    final boolean paid = type == NotificationType.BOOKING_CONFIRMED || cancelled && event.refundAmount() != null;
    context.setVariable("total", paid && event.totalAmount() != null ? money(event.totalAmount()) : null);
    context.setVariable("refundNote", cancelled ? refundNote(event) : null);
    context.setVariable("passengers", event.passengerNames() == null ? List.of() : event.passengerNames());
    return this.templateEngine.process("mail/booking", context);
  }

  // Cùng thông điệp với RefundNotice ở frontend để email và trang "Vé của tôi" nói giống nhau.
  private static String refundNote(final BookingReservationEvent event) {
    final Double amount = event.refundAmount();
    if (amount == null) {
      return "Đơn chưa thanh toán nên không phát sinh hoàn tiền.";
    }
    if (amount <= 0) {
      return "Vé này không đủ điều kiện hoàn tiền theo điều kiện giá vé đã mua.";
    }
    if (event.refundStatus() == RefundStatus.SUCCESS) {
      return "Đã hoàn " + money(amount) + " về phương thức thanh toán ban đầu. Ngân hàng có thể mất vài ngày để ghi có.";
    }
    if (event.refundStatus() == RefundStatus.FAILED) {
      return "Khoản hoàn " + money(amount) + " chưa xử lý tự động được. Bộ phận hỗ trợ sẽ hoàn thủ công cho bạn.";
    }
    return "Yêu cầu hoàn " + money(amount) + " đang được xử lý, tiền sẽ về phương thức thanh toán ban đầu.";
  }

  private static String money(final Double amount) {
    return NumberFormat.getCurrencyInstance(VI).format(amount);
  }

  private void send(final String to, final String subject, final String html) throws MessagingException {
    final MimeMessage message = this.mailSender.createMimeMessage();
    final MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
    helper.setFrom(this.from);
    helper.setTo(to);
    helper.setSubject(subject);
    helper.setText(html, true);
    this.mailSender.send(message);
  }
}
