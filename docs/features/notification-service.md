# Notification service — email qua Kafka

**Code:** `services/notification-service` (`event/BookingReservationConsumer`, `service/impl/NotificationServiceImpl`,
`service/impl/NotificationRecordServiceImpl`, `templates/mail/booking.html`); phía phát ở `booking-service`
(`event/BookingOutboxWriter`, `event/BookingOutboxRelay`, `config/KafkaProducerConfig`). Event: `common-lib/payload/event/BookingReservationEvent`.

## 5W1H

| | |
|---|---|
| **What** | Gửi email HTML cho khách khi booking được **xác nhận**, bị **huỷ**, hoặc **hết hạn** thanh toán. |
| **Why** | Khách cần biên nhận và thông báo đổi trạng thái mà không phải mở web. Tách thành service riêng để SMTP chậm/lỗi không ảnh hưởng luồng đặt vé. |
| **Who** | booking-service phát event; notification-service nhận và gửi. Người nhận là `Booking.contactInfo.email`. |
| **When** | Sau khi trạng thái booking đã **commit**: event ghi vào outbox cùng transaction, relay gửi Kafka trong khoảng 1 giây. |
| **Where** | Topic `booking.reservation.{confirmed,cancelled,expired,rescheduled,payment-failed,refunded}` (`rescheduled`: hãng đổi giờ khởi hành, email giờ mới; `payment-failed`: một lần thanh toán thất bại khi booking còn chờ thanh toán; `refunded`: tiền hoàn đã chuyển xong sau khi huỷ, chỉ khi email huỷ chưa báo "đã hoàn"); lịch sử gửi ở DB `airline_notification`, bảng `notifications`. |
| **How** | Kafka → consumer → ghi bản ghi (chống trùng theo `eventId`) → Thymeleaf → `JavaMailSender` → đánh dấu `SENT`/`FAILED`. |

## Luồng

```
booking-service                                            notification-service
───────────────                                            ────────────────────
confirmPayment / expireIfStale / markCancelled
  └─ publishEvent(BookingStatusChangedEvent)   (domain event nội bộ)
       └─ BookingOutboxWriter: insert booking_outbox (PENDING, eventId) CÙNG transaction
BookingOutboxRelay (@Scheduled mỗi 1s, tối đa 50 dòng PENDING, cũ nhất trước)
  ├─ đọc booking + hành khách theo lô (DB)
  ├─ 1 Feign flight-ops, 1 Feign payment cho cả lô
  └─ Kafka send(topic, key = bookingId) ──────────────────▶ BookingReservationConsumer
                                                              └─ NotificationServiceImpl.notifyBooking
                                                                   ├─ begin(): tx ngắn, tìm/ghi theo eventId
                                                                   ├─ render mail/booking.html
                                                                   ├─ SMTP (ngoài transaction)
                                                                   └─ markSent / markFailed
```

- Không phát event khi `abandonPending` (không khởi tạo được thanh toán): khách vẫn đang ở màn hình đặt vé.
- Booking không có email liên hệ thì bỏ qua (log `warn`).
- Flight-ops/payment lỗi khi làm giàu dữ liệu: vẫn phát event, các field đó `null`, email ẩn phần tương ứng.
- Kafka lỗi **tạm thời** (broker chết, timeout: `RetriableException` trong chuỗi cause): dòng outbox giữ `PENDING`
  (`attempts`, `last_error`), relay dừng lượt đó và thử lại ở lượt sau, nên event sau không vượt event trước của cùng
  booking. Luồng xác nhận/huỷ không bị ảnh hưởng; Kafka/booking-service chết giữa chừng cũng không mất event.
- Lỗi **vĩnh viễn** (trạng thái không có topic, lỗi serialize, record quá lớn): dòng thành `FAILED` + log `error`, relay
  đi tiếp để một dòng hỏng không chặn cả hàng đợi. Không có ngưỡng số lần thử: Kafka sập lâu không biến event thành
  `FAILED`.
- `eventId` sinh lúc ghi outbox nên gửi lại (relay retry, nhiều instance) vẫn bị consumer khử trùng.
- Dòng `PUBLISHED`/`SKIPPED` quá `booking.outbox.retention-days` (7) được xoá mỗi giờ; `FAILED` giữ lại để tra. Tắt relay:
  `BOOKING_OUTBOX_RELAY_ENABLED=false` (outbox vẫn được ghi, bật lại thì gửi tiếp).

```sql
USE airline_booking;
SELECT BIN_TO_UUID(event_id), BIN_TO_UUID(booking_id), booking_status, status, attempts, last_error, created_at
FROM booking_outbox WHERE status IN ('PENDING', 'FAILED') ORDER BY created_at;
```

## Event `BookingReservationEvent`

| Field | Ghi chú |
|---|---|
| `eventId`, `occurredAt` | UUIDv7 (`EventIds`), khoá chống trùng ở consumer |
| `bookingId`, `bookingReference`, `status` | `status` = `CONFIRMED` / `CANCELLED` / `EXPIRED` |
| `contactEmail` | người nhận |
| `flightNumber`, `originCode`, `destinationCode`, `departureTime` | có thể `null` (flight-ops lỗi) |
| `totalAmount` | số tiền thanh toán (VND), `null` nếu chưa thanh toán (vd. hết hạn) |
| `passengerNames` | "Họ Tên" từng hành khách |
| `refundAmount`, `refundStatus` | chỉ khi huỷ: amount `null` = chưa thanh toán, `0` = vé không được hoàn; status `PENDING`/`SUCCESS`/`FAILED`, `null` = không có yêu cầu hoàn. Email huỷ hiện câu hoàn tiền giống `RefundNotice` ở frontend |
| `details` | chỉ ở event xác nhận (`TicketDetails`, booking-service `TicketDetailsService` gom theo lô): giờ đến, thời gian bay, hãng, hạng và tên loại giá, số vé từng hành khách, ghế (theo cả đơn), hành lý miễn cước, suất ăn và dịch vụ, tiền ghế và dịch vụ. Email dựng tấm vé từ đây; giá vé = tổng trừ ghế và dịch vụ. Thiếu phần nào thì dòng đó bị bỏ |

Một record dùng chung cho 3 topic. Đổi schema: chỉ **thêm** field (rule `kafka-events.md`).

## Chống gửi trùng và thử lại

Kafka giao *ít nhất một lần*, còn gửi email thì không tự idempotent. `notifications.event_id` là unique:

| Trạng thái bản ghi khi event tới | Hành vi |
|---|---|
| chưa có | tạo `PENDING`, `attempts = 1`, gửi |
| `SENT` | bỏ qua (event giao lại) |
| `PENDING` / `FAILED` | `attempts + 1`, gửi lại |

SMTP lỗi → `FAILED` + `lastError`, ném `NotificationDeliveryException` → `DefaultErrorHandler` thử lại theo
`notification.retry.*` (mặc định 3 lần, cách 2s). Hết lượt thì message sang **dead letter topic** `<topic gốc>.dlt`
(`kafka.dead-letter-suffix`), bản ghi `FAILED` còn trong DB để tra:

```sql
USE airline_notification;
SELECT BIN_TO_UUID(event_id), type, recipient, status, attempts, last_error, created_at
FROM notifications WHERE status <> 'SENT' ORDER BY created_at DESC;
```

Cùng `bookingId` luôn vào cùng partition nên một event không bị hai consumer xử lý song song.

### Email đặt lại mật khẩu

- user-service `POST /auth/password/forgot` (luôn 200) lưu SHA-256 của token, hạn 30 phút, tối đa 3 link mỗi giờ mỗi
  tài khoản, rồi phát `PasswordResetRequestedEvent` lên `user.password.reset-requested` (key `userId`) sau commit.
- `PasswordResetConsumer` gửi email `mail/password-reset` có link `<frontend-url>/reset-password?token=...`; link đã hết
  hạn lúc tới lượt gửi thì bỏ qua. Bản ghi `notifications` loại `PASSWORD_RESET`, `bookingId` rỗng, không lưu token.
- `POST /auth/password/reset` đặt mật khẩu mới, đánh dấu mọi link của tài khoản đã dùng, tăng `tokenVersion` (mọi phiên
  cũ hết hiệu lực). `toString()` của event không in token vì Spring Kafka log payload khi gửi lỗi.
- Không đưa topic này vào danh sách gửi lại DLT của admin: link chỉ sống 30 phút, người dùng xin link mới.

### Dead letter topic (DLT)

| Topic | Nhận gì |
|---|---|
| `booking.reservation.{confirmed,cancelled,expired,rescheduled,payment-failed,refunded}.dlt` | message hết lượt thử lại (SMTP lỗi) và payload không đọc được (không thử lại) |

- Topic DLT do notification-service tạo lúc khởi động (`KafkaConsumerConfig`, 1 partition), key giữ nguyên `bookingId`.
- Payload giữ nguyên: event đọc được ghi lại JSON, payload hỏng giữ byte gốc. Header `kafka_dlt-exception-fqcn`,
  `kafka_dlt-exception-cause-fqcn`, `kafka_dlt-exception-message`, `kafka_dlt-original-topic`/`-offset` cho biết vì sao.
- **Không có consumer tự xử lý DLT.** Xem nội dung:

  ```bash
  docker exec airline-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092     --topic booking.reservation.confirmed.dlt --from-beginning --property print.key=true --property print.headers=true
  ```

- **Gửi lại sau khi SMTP chạy lại:** đẩy message về topic gốc (kèm header `__TypeId__` như producer). Bản ghi
  `FAILED` cùng `eventId` sẽ được gửi lại (`attempts + 1`), bản ghi đã `SENT` bị bỏ qua nên đẩy lại nhầm cũng không gửi trùng.
  Payload hỏng thì sửa ở phía producer, không đẩy lại.

## Chạy

- **IDE:** `docker compose -f docker-compose.dev.yml up -d` (MySQL, Kafka, Mailpit), chạy booking, payment, notification.
  Email xem ở **http://localhost:8025** (Mailpit, không gửi ra ngoài).
- **Compose đầy đủ:** service `mailpit` (UI `127.0.0.1:8025`) và `notification-service` (`SPRING_MAIL_HOST=mailpit`).
  Build image: `mvn package jib:dockerBuild -DskipTests`.
- **SMTP thật:** `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` qua `.env`
  (không commit), thêm `SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH=true`, `..._STARTTLS_ENABLE=true` tuỳ nhà cung cấp.
  Địa chỉ gửi: `app.mail.from`. Nút trong email dẫn về `app.mail.frontend-url` (`APP_FRONTEND_URL`, mặc định
  `http://localhost:5173`): "Vé của tôi" cho xác nhận/huỷ, trang tìm chuyến cho hết hạn.
- API vào duy nhất: `GET /api/admin/notifications` (chỉ admin, qua gateway; lọc `status`, `type`, `bookingId`, `recipient`, mới nhất trước, phân trang). Vì vậy service đăng ký Eureka. Không có API gửi lại: gửi lại email đi qua booking-service (gửi lại vé, hàng đợi email).
- DLT: `GET /api/admin/notifications/dlt` (số message chờ ở từng DLT) và `POST /api/admin/notifications/dlt/{topic}/replay?max=100` (chỉ admin, tối đa 500). Consumer group riêng `notification-service-dlt-replay` đọc DLT, gửi lại vào topic gốc (giữ header gốc như `__TypeId__`, bỏ header `kafka_dlt-*`), commit offset sau mỗi lượt poll. Chỉ đọc tới cuối DLT lúc bắt đầu nên message lỗi lại chờ lần sau. Consumer khử trùng theo `eventId` nên replay hai lần không gửi hai email. Ghi nhật ký `DEAD_LETTER_REPLAYED`.

## Test

- `NotificationServiceApplicationTests` (`mvn -pl services/notification-service -am test`, cần MySQL local như các E2E khác):
  Kafka nhúng → consumer → MySQL test DB → Thymeleaf thật, chỉ mock `JavaMailSender`. Kiểm: email HTML đúng tiêu đề/
  người nhận/nội dung và bản ghi `SENT`; cùng event hai lần chỉ gửi một email; SMTP lỗi → `FAILED` rồi thử lại thành công.
- `BookingOutboxRelayTest` (booking): đúng topic, key = `bookingId`, `eventId` của dòng outbox; huỷ mang kết quả hoàn
  tiền; Kafka lỗi thì giữ `PENDING` và dừng lượt (không vượt thứ tự); thiếu email thì `SKIPPED`; làm giàu theo lô.

## Lưu ý

- `JsonSerializer`/`JsonDeserializer` của Spring Kafka dùng **Jackson 2**: notification-service khai
  `jackson-datatype-jsr310` trực tiếp (service khác có nhờ eureka-client kéo theo). Thiếu nó thì `Instant` trong event
  không (de)serialize được.
- Chưa có API/công cụ gửi lại message trong DLT: đẩy lại tay bằng Kafka CLI (mục DLT ở trên).
- Outbox relay giả định **một instance** booking-service: nhiều instance cùng lấy một lô, gửi trùng (consumer khử trùng
  theo `eventId`) và ghi đè trạng thái dòng. Khi scale: ShedLock cho `run()`/`cleanUp()` (dependency mới, hỏi trước) hoặc
  claim dòng bằng cột lease; không giữ transaction `FOR UPDATE` suốt lúc gọi Feign/Kafka.

## Thêm một loại email mới

1. Producer phát integration event (record trong `common-lib/payload/event/`, có `eventId`) sau commit, kèm email người nhận.
2. Thêm topic vào `config-repo/notification-service.yaml` và `application.yaml` của notification.
3. Thêm giá trị `NotificationType` + nội dung (`COPY`) hoặc template mới; listener mỏng gọi service.
4. Thêm ca test (Kafka nhúng + mock `JavaMailSender`).
