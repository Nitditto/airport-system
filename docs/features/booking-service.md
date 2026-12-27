# Booking Service

**Code:** `services/booking-service` (port 5009, DB `airline_booking`). Orchestrator của luồng đặt vé: giữ ghế, tạo booking `PENDING`, khởi tạo thanh toán, rồi xác nhận / huỷ / hết hạn theo kết quả thanh toán. Liên quan: [`payment-service.md`](payment-service.md), [`refund.md`](refund.md), [`notification-service.md`](notification-service.md), [`flight-search.md`](flight-search.md).

## 1. Entity

Tất cả `extends BaseEntity`, không dùng annotation quan hệ JPA (tham chiếu service khác là cột `UUID`).

| Entity | Ghi chú |
|---|---|
| `Booking` | `bookingReference` (PNR, unique), `userId`, `flightId`, `flightInstanceId`, `airlineId`, `fareId`, `cabinClassType`, `seatInstanceIds` / `mealIds` / `ancillaryIds` (`UuidListConverter`, một cột), `paymentId` (null đến khi xác nhận), `bookingStatus`, `ticketIssued`, `ticketTimeLimit`, `contactInfo` (`@Embedded`). **Không** lưu snapshot giá: tổng tiền tính lúc tạo rồi gửi sang payment-service, `payments.amount` là nguồn giá đã thu |
| `Passenger` | Họ tên, email, phone, ngày sinh, giới tính, quốc tịch, `primaryUserId`, `bookingId`, `version` (optimistic lock) |
| `Ticket` | Mỗi hành khách một vé: `ticketNumber`, `ticketStatus`, `issuedAt`, `bookingId`, `passengerId` |
| `IdempotencyRecord` | Khoá `Idempotency-Key` theo `(userId, key)`: `requestHash`, `status`, `responseBody`, `claimedAt` |
| `BookingOutboxEvent` | Transactional outbox cho event `booking.reservation.*` (xem mục 5) |
| `CancelledFlightInstance` | Chuyến bị hãng huỷ còn cần dọn booking (xem `refund.md` mục 9) |

**Trạng thái** (`BookingStatus`): `PENDING → CONFIRMED | CANCELLED | EXPIRED`.
**Vé** (`TicketStatus`): tạo ở `BOOKED` cùng booking; `CANCELLED` khi booking huỷ, `EXPIRED` khi booking hết hạn; `issuedAt` được cập nhật lúc xác nhận thanh toán. `USED` / `REFUNDED` có trong enum nhưng chưa có luồng nào đặt.

## 2. API

Qua gateway (`/api/bookings`, mọi endpoint cần đăng nhập, quyền role ở `AccessPolicy`, ownership ở service):

| Endpoint | Ghi chú |
|---|---|
| `POST /api/bookings` | Header `Idempotency-Key` (tuỳ chọn). Trả `PaymentInitiateResponse` (link thanh toán, `expiresAt`) với 201 |
| `POST /api/bookings/trip` | Khứ hồi / nhiều chặng (2 đến 4 chuyến), cùng hành khách mọi chặng, một thanh toán cho tổng giá. Header `Idempotency-Key` như trên. Xem mục 3a |
| `GET /api/bookings/{id}` | Chủ booking, chủ hãng của chuyến, hoặc `SYSTEM_ADMIN` (chỉ đọc, `BookingReadAccess`) |
| `GET /api/bookings/user/history` | Lịch sử của người gọi, phân trang |
| `GET /api/bookings/airline` | Booking của hãng người gọi (owner); lọc `search`, `status`, `flightInstanceId`, phân trang |
| `GET /api/bookings/airline/flight-instances/{id}/manifest` | Danh sách hành khách của một suất bay thuộc hãng người gọi: mọi booking CONFIRMED (không phân trang, kèm hành khách, ghế, vé, suất ăn, dịch vụ) |
| `PATCH /api/bookings/{id}/cancel` | Chỉ chủ booking; hoàn tiền theo `RefundPolicy` (xem `refund.md`) |
| `GET /api/admin/bookings` | Chỉ admin; lọc `search`, `userId`, `airlineId`, `flightInstanceId`, `status`, `from`/`to`, phân trang |
| `GET /api/admin/bookings/stats?days=30` | Chỉ admin; `byStatus` (mọi booking theo trạng thái) và `daily` (booking tạo mỗi ngày theo giờ `admin.stats.zone`, mặc định Asia/Ho_Chi_Minh), `days` 1 đến 90 |
| `GET /api/bookings/airline/report?from&to` | Owner; như báo cáo admin nhưng chỉ một dòng cho hãng của người gọi (toàn số 0 khi không có booking), 403 khi chưa có hãng |
| `GET /api/admin/bookings/report?from=YYYY-MM-DD&to=YYYY-MM-DD` | Chỉ admin; mỗi hãng một dòng: booking tạo trong khoảng ngày (gồm cả `to`, giờ `admin.stats.zone`) đếm theo trạng thái hiện tại, và `collected` (VND từ payment SUCCESS/REFUNDED); tối đa 92 ngày, tiền thu nhiều trước |
| `GET /api/admin/bookings/{id}/timeline` | Chỉ admin; các mốc theo thời gian: `CREATED` (lúc tạo), `CONFIRMED` / `CANCELLED` (kèm `refundAmount`, `refundStatus`) / `EXPIRED` (từ dòng outbox cùng transaction đổi trạng thái), `TICKETS_ISSUED` (vé xuất sớm nhất), `TICKET_EMAIL_RESENT` (dòng outbox `CONFIRMED` thứ hai trở đi); mốc từ outbox có `emailStatus` và `emailSentAt`. Không có lần thử thanh toán |
| `POST /api/admin/bookings/{id}/cancel` | Chỉ admin; body `{refundMode: POLICY\|FULL\|NONE, reason}`; ghi nhật ký `BOOKING_CANCELLED_BY_ADMIN` |
| `POST /api/admin/bookings/{id}/resend-ticket` | Chỉ admin; booking `CONFIRMED` có email; ghi thêm một dòng outbox `CONFIRMED` (eventId mới) nên email vé được gửi lại; ghi nhật ký `BOOKING_TICKET_RESENT` |
| `GET /api/admin/ops/outbox?status=FAILED` | Chỉ admin; dòng outbox theo trạng thái (`PENDING`/`PUBLISHED`/`SKIPPED`/`FAILED`), cũ nhất trước, phân trang |
| `POST /api/admin/ops/outbox/{id}/retry` | Chỉ admin; đưa dòng `FAILED` về `PENDING` cho relay gửi lại; từ chối event `PENDING` (không có email) và khi booking đã đổi sang trạng thái khác event; ghi nhật ký `BOOKING_OUTBOX_RETRIED` |
| `DELETE /api/bookings/{id}` | Chỉ chủ booking, chỉ booking `CANCELLED`/`EXPIRED` (xoá vé, hành khách rồi booking); booking đang mở phải huỷ trước |

Nội bộ, không có route ở gateway: `PATCH /internal/bookings/{id}/confirm-payment` (payment-service gọi qua Feign; booking-service tự hỏi lại payment-service xem có payment `SUCCESS` không).

## 3. Luồng tạo booking (`BookingServiceImpl.createBooking`, không chạy trong transaction DB)

```
POST /api/bookings  (Idempotency-Key: cùng key + cùng body → trả lại kết quả lần đầu; khác body → 422; đang xử lý → 409)
 1. Mỗi hành khách một ghế khác nhau.
 2. BookingTargetResolver đối chiếu fare ↔ flight ↔ flight instance ↔ cabin (không tin id client gửi khớp nhau).
 3. Tính tổng: fare × số hành khách + phụ thu ghế (seat-service) + ancillary + suất ăn (ancillary-service).
 4. Giữ ghế (seat-service, có TTL, all-or-nothing).
 5. Lưu Booking PENDING + Passenger + Ticket (transaction ngắn riêng). Lỗi → nhả ghế.
 6. payment-service /internal/payments/initiate với amount do server tính, cổng (`paymentGateway`, bắt buộc),
    expiresAt = createdAt + booking.payment-window-minutes. Lỗi → bỏ booking + nhả ghế, ném lỗi lại.
```

## 3a. Hành trình nhiều chặng (`createTrip`)

- Mỗi chặng là một booking riêng (ghế, vé, check-in, danh sách hành khách vẫn theo từng chuyến), cùng `tripId`.
  Chặng đầu giữ payment của cả hành trình; các chặng sau có `paymentBookingId` = id chặng đầu và `totalAmount` = giá riêng.
  Mọi chỗ tra payment dùng `Booking.paymentKey()`.
- Tạo: kiểm và tính giá từng chặng, giữ ghế mọi chặng, ghi mọi chặng trong một transaction, rồi một
  `/internal/payments/initiate` trên chặng đầu cho tổng. Lỗi ở bước nào thì nhả ghế mọi chặng đã giữ.
- Xác nhận: gọi bằng id chặng nào cũng khoá mọi chặng (thứ tự id) và chốt ghế từng chặng; một chặng mất ghế thì trả ghế
  các chặng đã chốt và hoàn toàn bộ trên chặng đầu.
- Huỷ (khách, admin, hãng huỷ một chuyến): huỷ cả hành trình, một yêu cầu hoàn trên chặng đầu vì payment-service chỉ nhận
  một lần hoàn cho mỗi payment. Khách huỷ: số hoàn là tổng theo luật vé và giá riêng của từng chặng; đã có khách lên máy
  bay ở chặng nào thì không huỷ được. Hãng huỷ chuyến: hoàn toàn bộ.
- Báo cáo doanh thu theo hãng tính chặng theo `totalAmount`, không theo payment chung.
- Cột mới (`trip_id`, `payment_booking_id`, `total_amount`) đều nullable, `ddl-auto: update` tự thêm; không cần migration.

## 4. Xác nhận, huỷ, hết hạn

- **Xác nhận:** payment-service báo thành công qua Kafka (`payment.transaction.succeeded`, `PaymentEventConsumer`) và qua HTTP `confirm-payment`; cả hai đi qua `PaymentSettlementService.settle`, idempotent (khoá hàng). `PENDING → CONFIRMED`, gán `paymentId`, chốt ghế `BOOKED`, cập nhật vé.
- **Thanh toán đến muộn / mất ghế:** booking không xác nhận được dù đã trả → `settle` tự hoàn toàn bộ (`refund.md` mục 6).
- **Thanh toán thất bại** (`payment.transaction.failed`): chỉ ghi log, **không** huỷ booking vì khách còn được thanh toán lại trong hạn; booking `PENDING` hết hạn thì do cơ chế hết hạn bên dưới xử lý và nhả ghế.
- **Hết hạn:** `booking.payment-window-minutes` (mặc định 15) định nghĩa một chỗ ở `PaymentWindow`, dùng cho cả hạn booking lẫn hạn link cổng. Đọc booking `PENDING` quá hạn tự chuyển `EXPIRED`; `ExpiredBookingSweeper` quét mỗi 60s (lô 50, `BOOKING_EXPIRY_SWEEP_ENABLED`) để việc nhả ghế và email không phải chờ ai mở lại. `seat.hold.ttl-minutes` (seat-service) phải **lớn hơn** cửa sổ này.
- **Huỷ bởi khách:** `BookingCancellationService` + `BookingRefundService` (hoàn trước, huỷ sau).
- **Huỷ bởi admin:** cùng thứ tự; admin chọn `POLICY` (theo `RefundPolicy`), `FULL` (toàn bộ số đã trả, khi lỗi phía hãng) hoặc `NONE`. Booking đã huỷ thì trả nguyên trạng, không hoàn và không ghi nhật ký lần hai.
- **Hãng huỷ chuyến:** consumer `flight.instance.cancelled` (`FlightEventConsumer`) → `FlightCancellationService` huỷ mọi booking mở của chuyến và hoàn toàn bộ; `FlightCancellationSweeper` (60s, lô 20) làm tiếp phần dở.

## 5. Kafka

| Hướng | Topic | Ghi chú |
|---|---|---|
| Consume | `payment.transaction.succeeded` / `.failed` | Từ payment-service; `.failed` khi booking còn PENDING thì `PaymentNoticeService` ghi dòng outbox `kind = PAYMENT_FAILED` |
| Consume | `payment.refund.succeeded` | Từ payment-service khi refund thành SUCCESS (cổng hoặc admin đánh dấu tay): booking đã huỷ mà email huỷ chưa báo "đã hoàn" thì ghi dòng outbox `kind = REFUND_SUCCEEDED` |
| Consume | `flight.instance.cancelled` | Từ flight-ops-service |
| Consume | `flight.instance.rescheduled` | Từ flight-ops-service khi owner đổi giờ khởi hành: `FlightRescheduleService` ghi một dòng outbox `kind = FLIGHT_RESCHEDULED` cho mỗi booking CONFIRMED (id dòng cố định theo event + booking nên event gửi lại không xếp email lần hai) |
| Publish | `audit.event.recorded` | Thao tác của admin (`AuditEventProducer`, sau commit); user-service lưu vào nhật ký |
| Publish | `booking.reservation.confirmed` / `.cancelled` / `.expired` / `.rescheduled` / `.payment-failed` / `.refunded` | Qua **outbox**: `BookingOutboxWriter` ghi cùng transaction đổi trạng thái, `BookingOutboxRelay` (1s, lô 50, giữ 7 ngày) gửi Kafka; notification-service gửi email |

Lỗi tạm thời của consumer: thử lại 3 lần cách nhau 2s; hết lượt, lỗi nghiệp vụ (`BusinessException` / `ResourceNotFoundException`, không retry) hoặc payload không đọc được thì message sang **dead letter topic** `<topic gốc>.dlt` (`kafka.dead-letter-suffix`, mặc định `.dlt`, 1 partition) kèm header lý do lỗi, thay vì bị bỏ (`KafkaConsumerConfig`). Admin gửi lại qua `GET /api/admin/bookings/dlt` (số message chờ) và `POST /api/admin/bookings/dlt/{topic}/replay?max=100` (tối đa 500), cùng cơ chế với notification-service (`notification-service.md`). Consumer khử trùng theo `eventId` nên replay hai lần không xử lý hai lần.

## 6. Giao tiếp cross-service (Feign, theo tên Eureka)

`UserClient`, `FlightClient`, `SeatClient`, `PricingClient`, `AncillaryClient`, `AirlineClient`, `PaymentClient`. Đọc nhiều bản ghi dùng `batch-by-ids` (chia lô 200); `BookingEnrichmentService` làm giàu danh sách booking bằng một lời gọi mỗi loại. `FeignAuthForwardingConfig` chuyển tiếp JWT và `X-Forwarded-For` của người gọi. `FareIntegrationService` / `BookingPriceCalculator` tính giá.

## 7. Cấu hình (`application.yaml`)

`booking.payment-window-minutes`, `booking.expiry-sweep.*`, `booking.flight-cancellation-sweep.*`, `booking.outbox.*`, `kafka.topics.*`. Tên biến môi trường tương ứng xem file yaml.

## 8. Giới hạn đã biết

- Chưa có đổi vé; vé chưa có luồng `USED`.
- `Booking.airlineId` nullable ở schema (điền từ `BookingTarget` lúc tạo; booking cũ có thể null).
- Chưa kiểm chứng toàn bộ với cổng thanh toán thật (xem `payment-service.md`).
