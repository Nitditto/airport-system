# Giao tiếp liên dịch vụ (Inter-Service Communication)

> Đồng bộ: OpenFeign qua Eureka ([`openfeign-client.md`](openfeign-client.md)). Bất đồng bộ: Kafka ([`communication-patterns.md`](communication-patterns.md)). Rule chi tiết: [`feign-client.md`](../../.claude/rules/feign-client.md), [`kafka-events.md`](../../.claude/rules/kafka-events.md), [`n-plus-one-batching.md`](../../.claude/rules/n-plus-one-batching.md).

## 1. Vì sao phải gọi nhau

Database-per-service: entity chỉ lưu **id tham chiếu** (`UUID`) tới dữ liệu của service khác (ví dụ `Flight.airlineId`, `Booking.flightInstanceId`). Khi trả response đầy đủ (tên hãng, mẫu máy bay, sân bay...), service **làm giàu (enrich)** bằng cách lấy dữ liệu từ service sở hữu, qua Feign hoặc nhận sự kiện Kafka. Không service nào đọc DB của service khác.

## 2. Hai kênh đang dùng

| Kênh | Dùng khi | Ví dụ trong code |
|---|---|---|
| **Feign (đồng bộ)** | Request gốc cần kết quả ngay để trả response | booking → seat-service giữ ghế; booking → payment-service `initiate`; flight-ops nạp hãng/máy bay/sân bay cho danh sách chuyến; payment → booking `confirm-payment` |
| **Kafka (bất đồng bộ)** | Báo sự kiện, nhiều bên nghe, không bắt request gốc chờ | `payment.transaction.succeeded/failed` (payment → booking); `flight.instance.created` (flight-ops → seat); `flight.instance.cancelled`, `flight.instance.rescheduled` (flight-ops → booking); `booking.reservation.confirmed/cancelled/expired/rescheduled` (booking → notification, qua outbox); `seat.inventory.changed` (seat-service → flight-ops, đồng bộ `availableSeats`) |

Một số luồng dùng **cả hai** có chủ ý: payment-service gửi Kafka rồi mới gọi HTTP `confirm-payment` (đường bền vững + đường nhanh), `confirmPayment` ở booking idempotent nên nhận cả hai là an toàn.

## 3. Làm giàu dữ liệu đúng cách

1. Query cha có phân trang → gom id (`distinct`) → **một** lời gọi `batch-by-ids` mỗi loại dữ liệu (chia lô 200) → ghép bằng `Map`. Không Feign/repository trong vòng lặp.
2. Dữ liệu tham chiếu hiển thị đi qua một loader dùng chung của service (mẫu: `flight-ops-service/.../ReferenceDataLoader`, `booking-service/.../BookingEnrichmentServiceImpl`).
3. Với màn đọc, lỗi service đích có thể trả dữ liệu rỗng (không nuốt `FeignException.BadRequest`, vì đó là bug của ta); với luồng ghi thì phải dịch lỗi sang `BusinessException` / `ResourceNotFoundException`.

## 4. Giá trị và danh tính

- Giá tiền do server tính từ pricing/seat/ancillary-service; client không gửi số tiền. Các id client gửi cùng nhau được đối chiếu trước khi tính tiền (`BookingTargetResolver`).
- Danh tính luôn từ header `X-User-*` do gateway gắn (xem [`api-gateway-routing.md`](api-gateway-routing.md)); lời gọi service-to-service nằm ở `/internal/**`, không có route ở gateway.

## 5. Chưa có

Retry, circuit breaker, bulkhead ([`resilience-fault-tolerance.md`](resilience-fault-tolerance.md)); distributed tracing ([`observability.md`](observability.md)). Thêm một trong số này cần hỏi trước.
