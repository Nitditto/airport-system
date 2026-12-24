# Airline Microservices

Hệ thống quản lý hàng không dạng multi-module Maven (`com.nitditto:airline-microservice`,
repo `Nitditto/airport-system`), tách theo domain thành các microservice độc lập:
airline core, flight operations, location, pricing, seat, ancillary và user/auth.

Mỗi service có **database riêng** (database-per-service), đứng sau `api-gateway` (verify JWT tập trung)
và đăng ký qua Eureka (`service-registry`). Service gọi nhau bằng OpenFeign với tham chiếu `UUID` thô +
endpoint batch-fetch. Cấu hình dùng chung do `config-server` (native, thư mục `config-repo/`) phục vụ. Danh sách service, port và quy tắc đầy đủ:
[`../CLAUDE.md`](../CLAUDE.md).

## Tech stack

- Java 17 + Spring Boot 4.0.7 + Spring Cloud 2025.1.0
- MySQL + Spring Data JPA (Hibernate, `ddl-auto: update`)
- Khóa chính UUIDv7 sinh ở tầng ứng dụng (`BaseEntity` trong `common-lib`)
- JWT tự viết — phát hành ở `user-service`, verify ở `api-gateway` (Spring Cloud Gateway Server MVC)
- Spring Cloud Netflix Eureka, OpenFeign, Kafka (KRaft), Docker Compose + Jib
- Lombok, Maven multi-module reactor build

## Các service

Reactor 3 cấp: `root pom` → (`common-lib`, `cloud`, `services`) → `services/pom.xml` → 10 service.

| Service | Port | Domain (entity chính) |
|---|---|---|
| `user-service` | 5001 | `User` — đăng ký/đăng nhập, JWT, Spring Security |
| `airline-core-service` | 5002 | `Airline`, `Aircraft` |
| `flight-ops-service` | 5003 | `Flight`, `FlightInstance`, `FlightSchedule` |
| `location-service` | 5004 | `Airport`, `City` |
| `pricing-service` | 5005 | `Fare`, `FareRules`, `BaggagePolicy` |
| `seat-service` | 5006 | `CabinClass`, `SeatMap`, `Seat`, `SeatInstance`, `FlightInstanceCabin` |
| `ancillary-service` | 5008 | `Ancillary`, `InsuranceCoverage`, `Meal`, `FlightMeal`, `FlightCabinAncillary` |
| `booking-service` | 5009 | `Booking`, `Passenger`, `Ticket`, `IdempotencyRecord`, `BookingOutboxEvent` — điều phối đặt vé, huỷ, hết hạn |
| `payment-service` | 5010 | `Payment`, `Refund` — VNPay + Razorpay, IPN, đối soát, hoàn tiền |
| `notification-service` | 5011 | Email xác nhận/huỷ/hết hạn booking (consume Kafka; nhật ký email cho admin) |

`common-lib` là jar dùng chung: DTO (`payload/request`, `payload/response`), enum nghiệp vụ,
`@Embeddable` value object, `BaseEntity`, exception dùng chung. **Không** chứa `@Entity`,
business logic hay Service/Repository.

`cloud/` chứa 3 module hạ tầng: `service-registry` (Eureka, :8761), `config-server` (:8888) và
`api-gateway` (:5000).

## Cấu trúc một service

```
com.nitditto
├── controller/    @RestController
├── service/       interface nghiệp vụ
│   └── impl/       *ServiceImpl
├── repository/    Spring Data JPA interface
├── model/         @Entity (extends BaseEntity)
├── mapper/        static mapper Entity <-> DTO (viết tay)
├── exception/     GlobalExceptionHandler riêng (@RestControllerAdvice)
├── client/        @FeignClient gọi service khác
├── event/         Kafka producer/consumer
└── config/
```

Luồng xử lý: `Request → Controller → Service → ServiceImpl → Repository → MySQL`,
mapper lo phần Entity ↔ DTO.

## Build & run

Không có Maven Wrapper ở thư mục gốc — dùng `mvn` cài trên máy, luôn chạy từ thư mục gốc.

```bash
# Build toàn bộ reactor
mvn clean install

# Build / run một service
mvn -pl services/pricing-service -am clean install
mvn -pl services/pricing-service spring-boot:run

# Test
mvn test
mvn -pl services/pricing-service test -Dtest=ClassName#methodName

# Package bỏ qua test
mvn clean package -DskipTests
```

## Tài liệu

| Bạn đang định làm gì | Đọc file nào |
|---|---|
| Hiểu luật của dự án (nguồn quy tắc gốc) | [`../CLAUDE.md`](../CLAUDE.md) |
| **Bắt đầu code một service mới** | [`development/02-new-service-checklist.md`](development/02-new-service-checklist.md) |
| Viết entity / repository / service / controller | `development/03` → `development/06` |
| Trước khi mở Pull Request | [`development/08-definition-of-done.md`](development/08-definition-of-done.md) |

### `development/`

| File | Nội dung |
|---|---|
| [01-golden-rules.md](development/01-golden-rules.md) | 12 quy tắc vàng — đọc 5 phút, nhớ cả đời |
| [02-new-service-checklist.md](development/02-new-service-checklist.md) | Dựng service mới từ 0 tới chạy được (case thật: `seat-service`) |
| [03-entity-and-persistence.md](development/03-entity-and-persistence.md) | Entity, `BaseEntity`, UUIDv7, index, converter — ĐÚNG/SAI |
| [04-repository-and-queries.md](development/04-repository-and-queries.md) | Repository, phân trang, N+1, projection, Specification — ĐÚNG/SAI |
| [05-service-layer.md](development/05-service-layer.md) | Service/Impl, transaction, exception, logging, mapper — ĐÚNG/SAI |
| [06-api-layer.md](development/06-api-layer.md) | Controller, `ApiResponse<T>`, `@Valid`, HTTP status — ĐÚNG/SAI |
| [07-security.md](development/07-security.md) | JWT, phân quyền, không tin dữ liệu client gửi — ĐÚNG/SAI |
| [08-definition-of-done.md](development/08-definition-of-done.md) | Checklist tự soát trước khi mở PR |
| [09-bug-co-that-trong-repo.md](development/09-bug-co-that-trong-repo.md) | Bảo tàng bug thật đã gặp — học từ lỗi của chính dự án |

### `features/`

Tài liệu theo từng mảng kiến trúc/tính năng — mỗi file có phần **5W1H** (What/Why/Who/When/Where/How)
để trả lời "cái này sinh ra để làm gì" trước khi đi vào cách cài đặt.

| File | Trạng thái | Nội dung |
|---|---|---|
| [spring-cloud-service-discovery.md](features/spring-cloud-service-discovery.md) | 🟢 Đã có | Vì sao cần Eureka, cơ chế đăng ký/tra cứu/load balancing, Eureka vs Consul |
| [eureka-service-registry.md](features/eureka-service-registry.md) | 🟢 Đã có | Hướng dẫn cài đặt Eureka Server/Client từng bước |
| [openfeign-client.md](features/openfeign-client.md) | 🟢 Đã có | Hiện trạng Feign: client của từng service, truyền danh tính, lỗi/timeout, `/internal/**` |
| [flight-search.md](features/flight-search.md) | 🟢 Đã có | `GET /api/flights/search`: lọc DB + giá/sort/phân trang trong bộ nhớ, số lời gọi cố định, giới hạn và hướng CQRS |
| [docker-compose.md](features/docker-compose.md) | 🟡 Đã có, chưa chạy thử đầy đủ | Build image bằng Jib, chạy full stack bằng Docker Compose, env ghi đè, xử lý sự cố |
| [inter-service-communication.md](features/inter-service-communication.md) | 🟢 Đã có | Feign vs Kafka đang dùng ở đâu, làm giàu dữ liệu bằng batch, giá do server tính |
| [resilience-fault-tolerance.md](features/resilience-fault-tolerance.md) | ⬜ Chưa làm | Circuit Breaker/Retry/Fallback/Bulkhead với Resilience4j |
| [api-gateway-routing.md](features/api-gateway-routing.md) | 🟢 Đã có | Gateway Server MVC: route, JWT tập trung, bảng `AccessPolicy`, admin sửa hộ hãng (`ActingAdmin`), IP khách |
| [communication-patterns.md](features/communication-patterns.md) | 🟢 Đã có | Khi nào chọn Sync (Feign) vs Async (Kafka), áp vào luồng Booking/Payment, kèm hiện trạng thật |
| [observability.md](features/observability.md) | ⬜ Chưa làm | Correlation ID/Tracing (Zipkin), structured logging, metrics (Prometheus/Grafana) |
| [booking-service.md](features/booking-service.md) | 🟢 Đã có | Booking: entity, API, luồng tạo/xác nhận/huỷ/hết hạn, idempotency, outbox, huỷ chuyến |
| [payment-service.md](features/payment-service.md) | 🟢 Đã có | Payment: VNPay + Razorpay, `initiate` idempotent, IPN, đối soát, quy đổi VND→INR, hạn link |
| [refund.md](features/refund.md) | 🟡 Có code, chưa kiểm chứng với cổng thật | Hoàn tiền: huỷ do khách, thanh toán đến muộn, hãng huỷ chuyến; VNPay + Razorpay; vận hành refund thất bại |
| [notification-service.md](features/notification-service.md) | 🟢 Đã có | Email xác nhận/huỷ/hết hạn booking qua Kafka: event, chống gửi trùng theo eventId, thử lại, Mailpit, SMTP thật |
| [redis-cache.md](features/redis-cache.md) | 🟢 Đã có | Redis cache-aside cho Airport/City ở `location-service`: cache nào, key/TTL/serializer, batch MGET, evict, chịu lỗi khi Redis chết, debug |
| [config-server.md](features/config-server.md) | 🟢 Đã có | Spring Cloud Config Server (native): `config-repo/`, client `optional:` khi chạy IDE và bắt buộc trong compose, quy tắc nội dung, healthcheck |
