package com.nitditto.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.BookingStatus;
import com.nitditto.enums.CabinClassType;
import com.nitditto.model.Notification;
import com.nitditto.model.NotificationType;
import com.nitditto.payload.event.BookingReservationEvent;
import com.nitditto.payload.event.BookingReservationEvent.TicketDetails;
import com.nitditto.payload.event.BookingReservationEvent.TicketLine;
import com.nitditto.service.NotificationRecordService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

class BookingTicketEmailTest {

  private final NotificationRecordService recordService = mock(NotificationRecordService.class);
  private final JavaMailSender mailSender = mock(JavaMailSender.class);

  private String render(final BookingReservationEvent event) throws Exception {
    final ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
    resolver.setPrefix("templates/");
    resolver.setSuffix(".html");
    resolver.setTemplateMode(TemplateMode.HTML);
    resolver.setCharacterEncoding("UTF-8");
    final SpringTemplateEngine engine = new SpringTemplateEngine();
    engine.setTemplateResolver(resolver);
    when(this.mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
    when(this.recordService.begin(any(), any(), any(), any(), any()))
        .thenReturn(Optional.of(Notification.builder().build()));
    new NotificationServiceImpl(this.recordService, this.mailSender, engine, "no-reply@skyline.example",
        "http://localhost:5173", Clock.systemUTC()).notifyBooking(event, NotificationType.BOOKING_CONFIRMED);
    final ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
    verify(this.mailSender).send(sent.capture());
    return (String) sent.getValue().getContent();
  }

  private static BookingReservationEvent event(final TicketDetails details) {
    return new BookingReservationEvent(UUID.randomUUID(), Instant.now(), UUID.fromString(
        "00000000-0000-0000-0000-0000000000b1"), "BK7KD2QH01", BookingStatus.CONFIRMED, "khach@example.com",
        "SK201", "HAN", "SGN", LocalDateTime.of(2026, 12, 28, 20, 30), 3_420_000d,
        List.of("Nguyễn An", "Trần Bình"), null, null, details);
  }

  @Test
  void confirmedEmail_showsTheTicket() throws Exception {
    final String html = this.render(event(new TicketDetails(LocalDateTime.of(2026, 12, 28, 22, 35), "2h 05m",
        "SkyLine", "Phổ thông tiêu chuẩn", CabinClassType.ECONOMY,
        List.of(new TicketLine("Nguyễn An", "7380000000011", "14A"), new TicketLine("Trần Bình", "7380000000012", "14B")),
        List.of("14A", "14B"), 1, 23d, 7d, List.of("Cơm gà", "Hành lý thêm 10 kg"), 60_000d, 360_000d)));

    // Xuất ra để soát giao diện bằng mắt khi cần (không ảnh hưởng kết quả test).
    final String out = System.getProperty("ticketEmailOut");
    if (out != null) {
      Files.writeString(Path.of(out), html);
    }
    assertThat(html).contains("Số vé 7380000000011, ghế 14A", "Trần Bình", "ghế 14B", "Phổ thông, Phổ thông tiêu chuẩn",
        "Ký gửi 1 kiện, tối đa 23 kg. Xách tay 7 kg", "Cơm gà", "SK201, SkyLine", "22:35", "2h 05m",
        "Check-in online", "http://localhost:5173/bookings/00000000-0000-0000-0000-0000000000b1");
    // Giá vé = 3.420.000 - 60.000 - 360.000.
    assertThat(html).contains("Giá vé", "Chọn ghế", "Suất ăn và dịch vụ").containsPattern("3\\.000\\.000");
  }

  @Test
  void confirmedEmailWithoutDetails_keepsTheOldLayout() throws Exception {
    final String html = this.render(event(null));

    assertThat(html).contains("Nguyễn An", "Khởi hành").doesNotContain("Số vé", "Check-in online", "Giá vé");
  }
}
