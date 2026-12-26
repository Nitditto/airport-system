package com.nitditto.service.impl;

import com.nitditto.enums.CabinClassType;
import com.nitditto.enums.RefundStatus;
import com.nitditto.exception.NotificationDeliveryException;
import com.nitditto.model.Notification;
import com.nitditto.model.NotificationType;
import com.nitditto.payload.event.BookingLookupRequestedEvent;
import com.nitditto.payload.event.BookingReservationEvent.TicketDetails;
import com.nitditto.payload.event.BookingReservationEvent.TicketLine;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.event.PasswordResetRequestedEvent;
import com.nitditto.service.NotificationRecordService;
import com.nitditto.service.NotificationService;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
  private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
  private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("EEEE dd/MM/yyyy", VI);

  /** Nội dung theo loại email; {@code ctaPath} nối sau app.mail.frontend-url. */
  private record Copy(String subject, String headline, String message, String ctaLabel, String ctaPath) {
  }

  private static final Map<NotificationType, Copy> COPY = Map.of(
      NotificationType.BOOKING_CONFIRMED, new Copy("Xác nhận đặt vé %s", "Vé của bạn đã được xuất",
          "Thanh toán đã hoàn tất. Khi làm thủ tục, đưa mã đặt chỗ cùng giấy tờ tùy thân của từng hành khách.",
          "Xem vé điện tử", "/bookings"),
      NotificationType.BOOKING_CANCELLED, new Copy("Đặt chỗ %s đã được huỷ",
          "Đặt chỗ đã được huỷ", "Vé trong đặt chỗ này không còn dùng để làm thủ tục được nữa.",
          "Xem chi tiết đặt chỗ", "/bookings"),
      NotificationType.BOOKING_EXPIRED, new Copy("Đặt chỗ %s đã hết hạn thanh toán",
          "Đặt chỗ đã hết hạn thanh toán",
          "Chúng tôi chưa nhận được thanh toán trong thời gian giữ chỗ nên ghế đã được trả lại. Bạn chưa bị trừ tiền.",
          "Tìm chuyến bay khác", "/"),
      NotificationType.BOOKING_RESCHEDULED, new Copy("Chuyến bay của đặt chỗ %s đổi giờ khởi hành",
          "Chuyến bay đã đổi giờ khởi hành",
          "Hãng đã đổi giờ khởi hành, giờ mới ở bên dưới. Vé của bạn vẫn dùng được, hãy có mặt tại sân bay theo giờ mới.",
          "Xem chi tiết đặt chỗ", "/bookings"),
      NotificationType.PAYMENT_FAILED, new Copy("Thanh toán cho đặt chỗ %s chưa thành công",
          "Thanh toán chưa thành công",
          "Bạn chưa bị trừ tiền cho lần thanh toán này. Ghế vẫn được giữ đến hết thời hạn thanh toán, bạn có thể "
              + "thanh toán lại trong trang đặt chỗ.",
          "Thanh toán lại", "/bookings"),
      NotificationType.BOOKING_REFUNDED, new Copy("Đã hoàn tiền cho đặt chỗ %s", "Đã hoàn tiền",
          "Khoản hoàn cho đặt chỗ đã huỷ đã được chuyển đi.", "Xem chi tiết đặt chỗ", "/bookings"));

  private final NotificationRecordService recordService;
  private final JavaMailSender mailSender;
  private final TemplateEngine templateEngine;
  private final String from;
  private final String frontendUrl;
  private final Clock clock;

  public NotificationServiceImpl(final NotificationRecordService recordService, final JavaMailSender mailSender,
      final TemplateEngine templateEngine, @Value("${app.mail.from}") final String from,
      @Value("${app.mail.frontend-url:http://localhost:5173}") final String frontendUrl, final Clock clock) {
    this.clock = clock;
    this.recordService = recordService;
    this.mailSender = mailSender;
    this.templateEngine = templateEngine;
    this.from = from;
    this.frontendUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
  }

  @Override
  public void notifyBooking(final BookingReservationEvent event, final NotificationType type) {
    final Copy copy = COPY.get(type);
    final String subject = String.format(copy.subject(), event.bookingReference());
    final Optional<Notification> started = this.recordService.begin(event.eventId(), type, event.bookingId(),
        event.contactEmail(), subject);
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

  @Override
  public void notifyPasswordReset(final PasswordResetRequestedEvent event) {
    if (!event.expiresAt().isAfter(this.clock.instant())) {
      log.info("Skip expired password reset eventId={} userId={}", event.eventId(), event.userId());
      return;
    }
    final String subject = "Đặt lại mật khẩu SkyLine";
    final Optional<Notification> started = this.recordService.begin(event.eventId(), NotificationType.PASSWORD_RESET,
        null, event.email(), subject);
    if (started.isEmpty()) {
      log.info("Skip duplicate password reset eventId={} userId={}", event.eventId(), event.userId());
      return;
    }
    final Context context = new Context(VI);
    context.setVariable("fullName", event.fullName());
    // Token base64url nên không cần mã hoá thêm khi nối vào URL.
    context.setVariable("ctaUrl", this.frontendUrl + "/reset-password?token=" + event.resetToken());
    final Notification notification = started.get();
    try {
      this.send(event.email(), subject, this.templateEngine.process("mail/password-reset", context));
      this.recordService.markSent(notification.getId());
      log.info("Sent password reset eventId={} userId={}", event.eventId(), event.userId());
    } catch (final MailException | MessagingException ex) {
      this.recordService.markFailed(notification.getId(), ex.getMessage());
      log.warn("Password reset email failed eventId={} userId={}: {}", event.eventId(), event.userId(),
          ex.getMessage());
      throw new NotificationDeliveryException("Could not send notification " + event.eventId(), ex);
    }
  }

  @Override
  public void notifyBookingLookup(final BookingLookupRequestedEvent event) {
    if (!event.expiresAt().isAfter(this.clock.instant())) {
      log.info("Skip expired booking lookup eventId={} bookingId={}", event.eventId(), event.bookingId());
      return;
    }
    final String subject = "Link xem đặt chỗ " + event.bookingReference();
    final Optional<Notification> started = this.recordService.begin(event.eventId(), NotificationType.BOOKING_LOOKUP,
        event.bookingId(), event.email(), subject);
    if (started.isEmpty()) {
      log.info("Skip duplicate booking lookup eventId={} bookingId={}", event.eventId(), event.bookingId());
      return;
    }
    final Context context = new Context(VI);
    context.setVariable("bookingReference", event.bookingReference());
    // Token base64url nên không cần mã hoá thêm khi nối vào URL.
    context.setVariable("ctaUrl", this.frontendUrl + "/booking-lookup?token=" + event.lookupToken());
    final Notification notification = started.get();
    try {
      this.send(event.email(), subject, this.templateEngine.process("mail/booking-lookup", context));
      this.recordService.markSent(notification.getId());
      log.info("Sent booking lookup eventId={} bookingId={}", event.eventId(), event.bookingId());
    } catch (final MailException | MessagingException ex) {
      this.recordService.markFailed(notification.getId(), ex.getMessage());
      log.warn("Booking lookup email failed eventId={} bookingId={}: {}", event.eventId(), event.bookingId(),
          ex.getMessage());
      throw new NotificationDeliveryException("Could not send notification " + event.eventId(), ex);
    }
  }

  private String render(final BookingReservationEvent event, final NotificationType type, final Copy copy) {
    final Context context = new Context(VI);
    context.setVariable("headline", copy.headline());
    context.setVariable("message", copy.message());
    context.setVariable("ctaLabel", copy.ctaLabel());
    // Link thẳng tới đơn (cần đăng nhập) thay vì danh sách, để khách check-in hoặc đổi ghế ngay.
    context.setVariable("ctaUrl", this.frontendUrl + copy.ctaPath()
        + ("/bookings".equals(copy.ctaPath()) && event.bookingId() != null ? "/" + event.bookingId() : ""));
    context.setVariable("bookingReference", event.bookingReference());
    context.setVariable("flightNumber", event.flightNumber());
    context.setVariable("originCode", event.originCode());
    context.setVariable("destinationCode", event.destinationCode());
    context.setVariable("departTime",
        event.departureTime() == null ? null : event.departureTime().format(TIME_FORMAT));
    context.setVariable("departDate",
        event.departureTime() == null ? null : capitalize(event.departureTime().format(DATE_FORMAT)));
    final boolean cancelled = type == NotificationType.BOOKING_CANCELLED || type == NotificationType.BOOKING_REFUNDED;
    // Chỉ hiện số đã trả khi thật sự đã thanh toán: đơn hết hạn hoặc huỷ trước khi trả thì không có khoản nào.
    final boolean paid = type == NotificationType.BOOKING_CONFIRMED || cancelled && event.refundAmount() != null;
    context.setVariable("total", paid && event.totalAmount() != null ? money(event.totalAmount()) : null);
    context.setVariable("refundNote", cancelled ? refundNote(event) : null);
    context.setVariable("passengers", event.passengerNames() == null ? List.of() : event.passengerNames());
    context.setVariable("ticket", type == NotificationType.BOOKING_CONFIRMED && event.details() != null
        ? ticketView(event.details(), event.totalAmount()) : null);
    return this.templateEngine.process("mail/booking", context);
  }

  /** Các dòng đã định dạng sẵn cho tấm vé; dòng nào thiếu dữ liệu thì null và template bỏ qua. */
  record TicketView(String arriveTime, String arriveDate, String duration, String airline, String cabin,
      List<TicketLine> tickets, String seats, String baggage, List<String> extras, List<Charge> charges) {

    public boolean seatsOnTickets() {
      return !this.tickets.isEmpty() && this.tickets.stream().allMatch(t -> t.seatNumber() != null);
    }
  }

  record Charge(String label, String amount) {
  }

  private static final Map<CabinClassType, String> CABIN_LABELS = Map.of(CabinClassType.ECONOMY, "Phổ thông",
      CabinClassType.PREMIUM_ECONOMY, "Phổ thông đặc biệt", CabinClassType.BUSINESS, "Thương gia",
      CabinClassType.FIRST, "Hạng nhất");

  static TicketView ticketView(final TicketDetails details, final Double total) {
    final LocalDateTime arrival = details.arrivalTime();
    final String cabin = Stream.of(details.cabinClass() != null ? CABIN_LABELS.get(details.cabinClass()) : null,
        details.fareName()).filter(part -> part != null && !part.isBlank()).distinct()
        .collect(Collectors.joining(", "));
    final List<String> bags = new ArrayList<>();
    if (details.checkedBagPieces() != null && details.checkedBagPieces() > 0) {
      bags.add("Ký gửi " + details.checkedBagPieces() + " kiện"
          + (details.checkedBagMaxWeight() != null ? ", tối đa " + kg(details.checkedBagMaxWeight()) : ""));
    } else if (details.checkedBagPieces() != null) {
      bags.add("Không gồm hành lý ký gửi");
    }
    if (details.cabinBagMaxWeight() != null) {
      bags.add("Xách tay " + kg(details.cabinBagMaxWeight()));
    }
    return new TicketView(
        arrival != null ? arrival.format(TIME_FORMAT) : null,
        arrival != null ? capitalize(arrival.format(DATE_FORMAT)) : null,
        blankToNull(details.duration()),
        blankToNull(details.airlineName()),
        cabin.isEmpty() ? null : cabin,
        details.tickets() == null ? List.of() : details.tickets(),
        details.seatNumbers() == null || details.seatNumbers().isEmpty() ? null
            : String.join(", ", details.seatNumbers()),
        bags.isEmpty() ? null : String.join(". ", bags),
        details.extras() == null ? List.of() : details.extras(),
        charges(details, total));
  }

  // Giá vé = tổng đã trả trừ ghế và dịch vụ (pricing không lưu giá lúc mua); thiếu một phần thì chỉ hiện tổng.
  private static List<Charge> charges(final TicketDetails details, final Double total) {
    if (total == null || details.seatAmount() == null || details.extrasAmount() == null) {
      return List.of();
    }
    final double fare = total - details.seatAmount() - details.extrasAmount();
    if (fare < 0) {
      return List.of();
    }
    final List<Charge> charges = new ArrayList<>();
    charges.add(new Charge("Giá vé", money(fare)));
    if (details.seatAmount() > 0) {
      charges.add(new Charge("Chọn ghế", money(details.seatAmount())));
    }
    if (details.extrasAmount() > 0) {
      charges.add(new Charge("Suất ăn và dịch vụ", money(details.extrasAmount())));
    }
    return charges.size() > 1 ? charges : List.of();
  }

  private static String kg(final Double weight) {
    return (weight % 1 == 0 ? String.valueOf(weight.intValue()) : String.valueOf(weight)) + " kg";
  }

  private static String blankToNull(final String text) {
    return text == null || text.isBlank() ? null : text;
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

  // Phòng khi JDK trả tên thứ viết thường ("thứ ba 08/12/2026").
  private static String capitalize(final String text) {
    return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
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
