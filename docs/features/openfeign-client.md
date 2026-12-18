# Spring Cloud OpenFeign (Declarative HTTP Client)

> Rule bắt buộc nằm ở [`.claude/rules/feign-client.md`](../../.claude/rules/feign-client.md) (nguồn đúng khi mâu thuẫn). File này mô tả **hiện trạng** và lý do. Liên quan: [`inter-service-communication.md`](inter-service-communication.md), [`eureka-service-registry.md`](eureka-service-registry.md).

## 1. Hiện trạng

Feign là cách **duy nhất** các service gọi HTTP đồng bộ sang nhau. Mọi client khai bằng tên Eureka (`@FeignClient(name = "payment-service")`), đặt ở package `client/` của **service gọi**:

| Service gọi | Client |
|---|---|
| `booking-service` | `UserClient`, `FlightClient`, `SeatClient`, `PricingClient`, `AncillaryClient`, `AirlineClient`, `PaymentClient` |
| `payment-service` | `BookingClient`, `UserClient` |
| `flight-ops-service` | `AirlineClient`, `LocationClient`, `PricingClient`, `SeatClient` |
| `pricing-service` | `AirlineClient`, `FlightClient`, `SeatClient` |
| `ancillary-service` | `AirlineClient`, `FlightClient`, `SeatClient` |
| `seat-service` | `AirlineClient` |

Không còn lớp `*IntegrationService` dùng `RestTemplate` ở flight-ops-service (đã chuyển sang Feign; mẫu nạp dữ liệu tham chiếu là `ReferenceDataLoader`). Chỗ duy nhất dùng `RestTemplate` là `ActingAdmin` của gateway (gateway Server MVC không dùng Feign) và một bean `RestTemplate` chưa còn người dùng trong `flight-ops-service/config/AutoConfig`.

## 2. Quy ước chính

- Kiểu trả về `ApiResponse<T>` (khớp wrapper của service đích); riêng lời gọi cần đọc status như `PaymentClient.initiatePayment` trả `ResponseEntity<ApiResponse<T>>`.
- DTO dùng chung ở `common-lib/payload`, không copy sang service gọi.
- **Cấm Feign trong vòng lặp**: đọc nhiều bản ghi qua `POST .../batch-by-ids` (`@Size(max = 200)`, phía gọi chia lô 200). Xem [`n-plus-one-batching.md`](../../.claude/rules/n-plus-one-batching.md).
- Endpoint chỉ dành cho service gọi nhau nằm ở **`/internal/**`** (vd. `/internal/payments/initiate`, `/internal/bookings/{id}/confirm-payment`) và **không có route ở gateway**.

## 3. Danh tính và header

Feign không tự forward header của request gốc. Hai cơ chế:

- Truyền tường minh `@RequestHeader("X-User-Id")` khi service đích cần biết user.
- `FeignAuthForwardingConfig` (booking-service, payment-service) chỉ chuyển tiếp **`Authorization`** (để service tự verify JWT như user-service thấy đúng người dùng) và **`X-Forwarded-For`** (IP khách cho `vnp_IpAddr`); không copy mọi header. Ngoài request HTTP (Kafka listener, scheduler, `AFTER_COMMIT`) không có gì để chuyển tiếp.

## 4. Lỗi, timeout, retry

- Bọc `FeignException` ở tầng service, dịch sang `BusinessException` / `ResourceNotFoundException`; lời gọi bù trừ dùng hậu tố `*Quietly`; mọi service có Feign đều có `handleFeign(FeignException)` trong `GlobalExceptionHandler` (404 / 503 / 502, message chung).
- **Không dùng `ErrorDecoder` toàn cục, không có retry hay circuit breaker** (Resilience4j chưa có, xem [`resilience-fault-tolerance.md`](resilience-fault-tolerance.md)). Timeout dùng mặc định của Spring Cloud OpenFeign, trừ payment-service: client `booking-service` có timeout riêng ngắn (`spring.cloud.openfeign.client.config`, HttpClient 5) vì `confirm-payment` chạy trên thread request `/verify`.
- Không giữ transaction DB trong lúc gọi Feign: service điều phối khai `@Transactional(propagation = NOT_SUPPORTED)` và ghi DB bằng bean riêng (mẫu `BookingServiceImpl.createBooking`).
