# API Gateway & Routing (Spring Cloud Gateway Server MVC)

**Code:** `cloud/api-gateway` (port 5000) — `config/RouteConfig` (route + filter), `config/AccessPolicy` (bảng quyền), `config/ActingAdmin` (admin sửa/xoá hộ hãng), `config/JwtUtil`, `config/CorsConfig`.
Rule chi tiết: [`.claude/rules/security-identity.md`](../../.claude/rules/security-identity.md). Liên quan: [`eureka-service-registry.md`](eureka-service-registry.md), [`config-server.md`](config-server.md).

## 1. Vai trò

Gateway là điểm vào duy nhất của client (chỉ cổng 5000, Eureka và MySQL/Kafka được publish ra host). Nó:

1. Định tuyến `path → service` qua Eureka (`lb://`), mỗi service đúng một `RouterFunction` trong `RouteConfig`.
2. **Verify JWT một lần ở đây** (service nghiệp vụ không có Spring Security), kiểm **role** theo bảng `AccessPolicy`, rồi gắn `X-User-Id`, `X-User-Email`, `X-User-Roles`.
3. Ghi đè `X-Forwarded-For` bằng IP thật của khách (payment-service dùng cho `vnp_IpAddr`).
4. CORS theo danh sách origin cấu hình.

Quyền **sở hữu** bản ghi (owner A sửa dữ liệu của owner B) **không** ở gateway mà ở `*ServiceImpl`, đối chiếu qua `X-User-Id`.

> Gateway là Spring Cloud Gateway **Server MVC** (servlet, `spring-cloud-starter-gateway-server-webmvc`), **không phải WebFlux**: filter là hàm `ServerRequest → ServerRequest` trong `RouteConfig.before(...)`, không có `GlobalFilter`.

## 2. Route

| Route | Service | Path |
|---|---|---|
| `auth-routes` | `user-service` | `/auth/**` (không JWT; xoá mọi `X-User-*` client tự gửi) |
| `user-service-core-routes` | `user-service` | `/api/users/**` |
| `location-service-routes` | `location-service` | `/api/cities/**`, `/api/airports/**`, `/api/admin/airports/**`, `/api/admin/cities/**` |
| `airline-core-routes` | `airline-core-service` | `/api/airlines/**`, `/api/aircrafts/**` |
| `seat-service-routes` | `seat-service` | `/api/cabin-classes/**`, `/api/seat-maps/**`, `/api/seats/**`, `/api/seat-instances/**`, `/api/flight-instance-cabins/**`, `/api/aircraft-seat-templates/**`, `/api/admin/seats/**` |
| `flight-ops-routes` | `flight-ops-service` | `/api/flights/**`, `/api/flight-instances/**`, `/api/flight-schedules/**`, `/api/admin/flight-instances/**` |
| `pricing-service-routes` | `pricing-service` | `/api/fares/**`, `/api/fare-rules/**`, `/api/baggage-policies/**` |
| `ancillary-service-routes` | `ancillary-service` | `/api/meals/**`, `/api/ancillaries/**`, `/api/insurance-coverages/**`, `/api/flight-meals/**`, `/api/flight-cabin-ancillaries/**` |
| `booking-service-routes` | `booking-service` | `/api/bookings/**`, `/api/admin/bookings/**`, `/api/admin/ops/outbox/**` |
| `payment-service-routes` | `payment-service` | `/api/payments/**` |

- Không strip prefix: path client gọi = path service nhận.
- **Không có route cho `/internal/**`**: endpoint service-to-service (`/internal/bookings`, `/internal/payments`, ...) chỉ gọi được từ trong mạng Docker qua Feign, nên không cần luật quyền nào.
- `notification-service-routes` → `notification-service`: chỉ `/api/admin/notifications/**` (nhật ký email, chỉ admin).

## 3. Luồng một request

```
authorize(request)
 ├─ AccessPolicy.resolve(method, path)      // path bất thường (.., //, %, /./) → không khớp luật → 403
 ├─ PUBLIC            → xoá X-User-* client gửi, đi tiếp không cần JWT
 ├─ không JWT/sai JWT → 401 (UnauthorizedException)
 ├─ không có luật     → 403
 ├─ AUTHENTICATED     → đi tiếp với X-User-* lấy từ JWT
 └─ role không đủ     → 403; OWNER_OR_ACTING_ADMIN + admin → ActingAdmin (mục 5)
```

`X-User-*` luôn dùng `headers.set` (không `add`) nên giá trị client tự gửi bị ghi đè. `X-Acting-Admin-Id` / `X-Acting-Airline-Id` do client gửi cũng bị xoá trước khi gateway tự đặt lại.

## 4. `AccessPolicy`: bảng quyền duy nhất

Luật khai báo theo thứ tự, **luật đầu tiên khớp thắng, không khớp luật nào = từ chối**. Thêm endpoint = thêm dòng trong `RULES` + ca allow/deny trong `AccessPolicyTest`, không viết thêm nhánh `if`.

| `Access` | Ai được gọi |
|---|---|
| `PUBLIC` | Không cần đăng nhập. Thêm dòng PUBLIC là quyết định bảo mật |
| `AUTHENTICATED` | Mọi người dùng đã đăng nhập |
| `OWNER` | `ROLE_AIRLINE_OWNER` |
| `OWNER_OR_ADMIN` | Owner hoặc `ROLE_SYSTEM_ADMIN` |
| `OWNER_OR_ACTING_ADMIN` | Owner, hoặc admin đóng vai chủ hãng (mục 5) |
| `ADMIN` | `ROLE_SYSTEM_ADMIN` |

Các nhóm luật hiện có (xem `AccessPolicy.RULES` để có danh sách đầy đủ):

- **Công khai** (khách tìm chuyến): `GET /api/airports…`, `GET /api/flights/search`, `GET /api/flights/fare-calendar`, `GET /api/flight-instances/search`, `GET /api/cabin-classes/aircraft/{id}`, `POST /api/fares/search`, `GET /api/payments/check-payment-vnpay`, `GET /api/payments/vnpay-ipn` (VNPay gọi server-to-server, tự kiểm chữ ký).
- **Admin** (dữ liệu gốc): `GET /api/admin/airports` (phân trang, cả sân bay ngừng dùng); `POST /api/admin/cities/import` và `POST /api/admin/airports/import` nhận `multipart/form-data` phần `file` (CSV UTF-8, tối đa 5000 dòng; có lỗi thì không ghi dòng nào và trả lỗi theo số dòng).
- **Admin**: `GET /api/airlines`; `/api/admin/**` (kể cả `/api/admin/airlines/{id}/(approve|reactivate|suspend|ban)` và `POST /api/admin/airlines/batch-by-owner-ids`); `GET /api/users`, `POST /api/users/batch-by-ids`, `PATCH /api/users/{id}/(status|role)` (user-service kiểm lại người gọi còn là admin hoạt động trong DB, vì JWT cũ của admin đã bị khoá/hạ quyền vẫn qua gateway tới khi hết hạn; nhờ vậy luôn còn ít nhất một admin); ghi `flight-instance-cabins`, `cities`, `airports`.
- **Batch đọc**: `POST /api/<resource>/batch-by-ids` là đọc (`AUTHENTICATED`), chỉ với resource nằm trong allowlist; resource mới phải được thêm tường minh.
- **Ghi của khách**: `POST /api/seat-instances/(hold|release)`, và cả nhóm `users|bookings|payments` là `AUTHENTICATED` (ownership kiểm ở service).
- **Dữ liệu hãng** (`AIRLINE_DATA`: airlines, aircrafts, cabin-classes, seat-maps, seats, flights, schedules, fares, meals, ancillaries…): đọc cần đăng nhập; **tạo mới chỉ `OWNER`**; **sửa/xoá (`PUT|PATCH|DELETE`) là `OWNER_OR_ACTING_ADMIN`**.

## 5. Admin sửa/xoá hộ hãng (`ActingAdmin`)

Admin gửi `PUT|PATCH|DELETE` lên dữ liệu hãng kèm header **`X-Acting-Airline-Id: <airlineId>`**. Gateway gọi `GET airline-core-service/api/airlines/{id}` (RestTemplate `@LoadBalanced`, timeout 2s/5s) lấy `ownerId`, rồi chuyển tiếp request **như do chính chủ hãng gửi**: `X-User-Id = chủ hãng`, `X-User-Roles = ROLE_AIRLINE_OWNER`, kèm `X-Acting-Admin-Id = admin thật`.

- Huỷ chuyến của hãng nào đó thì admin dùng `POST /api/admin/flight-instances/{id}/cancel` (kèm lý do, ghi nhật ký `FLIGHT_INSTANCE_CANCELLED_BY_ADMIN`), không đóng vai; danh sách chuyến mọi hãng ở `GET /api/admin/flight-instances` (lọc `airlineId`, `departureAirportId`, `arrivalAirportId`, `status`, `from`/`to` theo ngày khởi hành). Tỉ lệ lấp đầy theo hãng ở `GET /api/admin/flight-instances/load-factor?from&to` (chuyến không huỷ cất cánh trong khoảng, tối đa 92 ngày: số chuyến, tổng ghế, ghế đã bán). Owner xem dòng của hãng mình ở `GET /api/flight-instances/load-factor?from&to`.
- Mọi kiểm tra sở hữu, trạng thái hãng (`canWrite`, hãng bị khoá vẫn chặn cả admin) và kiểm tra chéo cabin/aircraft/flight ở service chạy nguyên; service không phải đổi gì.
- Thiếu/sai header → 400; không có hãng → 404; không tra được → 503 (fail closed). Admin **không tạo mới** dữ liệu hãng.
- Mỗi lần đóng vai ghi một dòng log logger `audit.admin-act`. Giới hạn: cột `updatedById` ghi chủ hãng, dấu vết admin chỉ có ở log gateway.
- Tài khoản vừa là admin vừa là owner thì không đóng vai (đi như owner).

### Nhân viên hãng (`ROLE_AIRLINE_STAFF`)

- Chủ hãng tạo và khoá/mở nhân viên ở `/api/users/airline-staff` (luật `OWNER_WITH_AIRLINE`): gateway tra hãng của chủ hãng (`GET airline-core-service/api/airlines/admin`) và đặt `X-Airline-Id`; chủ hãng chưa có hãng → 403. Tài khoản nhân viên lưu `users.airline_id`, JWT có claim `airlineId`.
- Nhân viên gọi vào dữ liệu hãng (`AccessPolicy.isAirlineScoped`: nhóm `AIRLINE_DATA` và `/api/bookings/airline/**`) được chuyển tiếp như chủ hãng của hãng đó (`X-User-Id` = chủ hãng, `X-User-Roles` = owner, kèm `X-Acting-Staff-Id`), giống admin đóng vai. Thao tác ghi log `audit.staff-act`.
- Việc nhân viên được làm do role quyết định: đọc dữ liệu hãng, danh sách booking và hành khách, check-in/lên máy bay (`OWNER_OR_STAFF`). Không sửa/tạo dữ liệu hãng, không xem báo cáo doanh thu (`/api/bookings/airline/report`, `/api/flight-instances/load-factor` chỉ `OWNER`).
- Ngoài dữ liệu hãng (hồ sơ, đổi mật khẩu...) nhân viên đi bằng danh tính của chính mình. `X-Airline-Id` và `X-Acting-Staff-Id` client tự gửi luôn bị xoá.

## 6. IP thật của khách (`X-Forwarded-For`)

Gateway ghi đè `X-Forwarded-For` trên mọi route bằng IP khách (địa chỉ kết nối TCP) và bỏ giá trị client tự gửi; payment-service dùng nó cho `vnp_IpAddr`. Cấu hình `gateway.client-ip.trust-forwarded-for` (mặc định `false`): chỉ đặt `true` khi gateway đứng sau reverse proxy tin cậy đã tự ghi `X-Forwarded-For`, khi đó lấy địa chỉ IPv4/IPv6 hợp lệ đầu tiên của header (giá trị không hợp lệ bị bỏ, dùng địa chỉ kết nối).

## 7. Cấu hình

| Khoá | Ý nghĩa |
|---|---|
| `jwt.secret` (`JWT_SECRET`, không có default) | Khoá verify JWT, cùng khoá với user-service |
| `gateway.cors.allowed-origins` (`CORS_ALLOWED_ORIGINS`) | Origin cách nhau bằng dấu phẩy; để trống = chặn mọi origin |
| `gateway.client-ip.trust-forwarded-for` | Xem mục 6 |
| `spring.http.clients.connect-timeout` / `read-timeout` | 2s / 15s, để một service treo không giữ thread gateway vô hạn |
| `management.endpoints.web.exposure.include` | Chỉ `health` |

Gateway lấy cấu hình dùng chung từ config-server (`spring.config.import`) và đăng ký Eureka. Rate limiting chưa có (cần Redis, hiện chỉ `location-service` dùng Redis).
