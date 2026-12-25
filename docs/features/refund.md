# Hoàn tiền khi huỷ booking

> Phạm vi: khách huỷ một booking **đã thanh toán** (`CONFIRMED`). Hiện thực: `booking-service` (quyết định số tiền) +
> `payment-service` (ghi nhận và thực hiện với cổng thanh toán). Hỗ trợ **VNPay** và **Razorpay** (mục 8).

## 1. Luồng

```
Khách ──PATCH /api/bookings/{id}/cancel──► booking-service (KHÔNG chạy trong transaction DB)
   1. Chỉ chủ booking được huỷ.
   2. Booking CONFIRMED: lấy payment (payment-service), FareRules (pricing-service), giờ bay (flight-ops-service)
      → RefundPolicy quyết định số tiền hoàn.
   3. Số tiền > 0: POST /internal/payments/refund (payment-service, Feign nội bộ, không có route ở gateway)
        payment-service: ghi Refund PENDING (commit) → gọi API hoàn tiền VNPay → ghi SUCCESS/FAILED (commit)
   4. Đổi booking CANCELLED + huỷ vé (transaction riêng) → nhả ghế → trả response kèm refundAmount/refundStatus/refundNote.
```

Thứ tự **hoàn tiền trước, huỷ sau** là chủ ý. Nếu payment-service không ghi nhận được yêu cầu, booking giữ nguyên và khách
thử lại; yêu cầu hoàn là idempotent theo payment nên thử lại sau khi lỡ commit huỷ vẫn an toàn. Đảo thứ tự thì crash giữa
hai bước làm mất yêu cầu hoàn tiền mà không còn cách nào kích hoạt lại (booking đã `CANCELLED`).

## 2. Chính sách (`RefundPolicy`, lấy từ `FareRules`)

Cùng các thông số frontend đang hiển thị cho khách (`isRefundable`, `cancellationFee`, `refundDeadlineDays`).

| Tình huống | Kết quả |
|---|---|
| Fare không có rules, hoặc `isRefundable` ≠ true | **Cho huỷ, không hoàn** |
| Chuyến đã khởi hành | Cho huỷ, không hoàn |
| Quá hạn (`refundDeadlineDays` ngày trước giờ bay; biên **được** hoàn) | Cho huỷ, không hoàn |
| Không có hạn (`null`/`0`) | Hoàn đến lúc khởi hành |
| Còn lại | Hoàn `đã thanh toán − cancellationFee`, làm tròn số nguyên; phí ≥ số đã trả thì không hoàn |

- Ba thông số trên được **chốt vào booking lúc đặt** (`fareRefundable`, `fareCancellationFee`, `fareRefundDeadlineDays`): owner sửa hay xoá fare sau đó không đổi quyền hoàn của khách đã đặt. Booking tạo trước khi có các cột này (`fareRefundable` = null) vẫn đọc FareRules hiện tại từ pricing-service. Migration `022-booking-refund-rules-snapshot.sql`.
- `cancellationFee` được hiểu là **số tiền cố định** cùng đơn vị với fare (không phải %), `null` = 0.
- Giờ bay tính theo **múi giờ sân bay đi** (mặc định `Asia/Ho_Chi_Minh` nếu thiếu).
- Booking chưa thanh toán (`PENDING`) khi huỷ: không có gì để hoàn, chỉ nhả ghế.
- Lỗi khi tra pricing/flight/payment **không** bị coi là "không có rules": huỷ thất bại để thử lại, không đoán chính sách.

## 3. Thiết kế an toàn cho tiền

- **Một payment chỉ có tối đa một refund** (`refunds.payment_id` unique). Gọi lặp trả lại yêu cầu cũ; hai request song song
  chỉ gọi cổng đúng một lần (đã có test chạy trên MySQL thật). Số tiền khác với refund đã có bị từ chối.
- **Không bao giờ giữ transaction DB trong lúc gọi cổng**: ghi nhận (commit) → gọi cổng → ghi kết quả (commit).
- Kết quả cổng được phân loại:
  - `SUCCESS` (mã `00`): refund `SUCCESS`, payment `REFUNDED`.
  - `REJECTED` (mã khác `00`, hoặc VNPay chưa cấu hình): **chắc chắn chưa hoàn**, refund `FAILED`, retry tự do.
  - `UNKNOWN` (timeout, lỗi mạng, phản hồi sai chữ ký/không đọc được): **tiền có thể đã được hoàn**. Refund `FAILED` với
    `outcome_unknown = true`, lý do bắt đầu bằng `UNKNOWN OUTCOME`.
- **Không có retry tự động.** Hệ thống chưa kiểm chứng được cách VNPay xử lý yêu cầu trùng, nên không tự gọi lại khi kết quả
  không rõ. Refund `PENDING` bị bỏ dở (tiến trình chết giữa lúc gọi cổng) cũng không tự chạy lại.
- Huỷ booking **vẫn hoàn tất** khi cổng lỗi: khách nhận `refundStatus = FAILED` kèm ghi chú "xử lý thủ công".

## 4. Vận hành: xử lý refund thất bại

Các endpoint `/api/admin/refunds/**` **chỉ ADMIN** gọi được qua gateway; booking-service gọi nội bộ qua Feign
(`/internal/payments/refund`).

1. Liệt kê: `GET /api/admin/refunds?status=FAILED`.
2. Xem `failureReason`. Nếu bắt đầu bằng `UNKNOWN OUTCOME`: **vào cổng merchant của VNPay kiểm tra giao dịch** đã được hoàn chưa.
3. Retry: `POST /api/admin/refunds/{id}/retry`. Với `UNKNOWN OUTCOME` (và refund `PENDING` bị bỏ dở) phải thêm
   `?confirmNotRefunded=true` sau khi đã xác nhận ở cổng là **chưa hoàn**. Thiếu tham số này bị từ chối và không gọi cổng.
4. Nếu đã hoàn ở cổng (hoàn tay, hoặc lần gọi trước thực ra đã thành công): `PATCH /api/admin/refunds/{id}/mark-succeeded`
   với body `{providerTransactionNo, reason}`. Không gọi cổng; ghi refund `SUCCESS`, payment `REFUNDED` và nhật ký
   `REFUND_MARKED_SUCCEEDED`. Chỉ cho refund `FAILED`, hoặc `PENDING` đã treo quá 15 phút; refund đã `SUCCESS` bị từ chối.

### Payment trùng (`DUPLICATE`)

Khách trả hai lần cho một booking: lần sau thành `DUPLICATE` (tiền đã bị thu, không báo booking).
`POST /api/admin/payments/{id}/refund-duplicate` hoàn **toàn bộ** payment đó qua cổng, đúng một lần gọi:
- Chỉ nhận payment `DUPLICATE`; gọi lặp trả về khoản hoàn đã có, không gọi cổng lần hai (unique `payment_id`).
- Thất bại hoặc không rõ kết quả: refund `FAILED`, **không tự thử lại**; xử lý tiếp ở mục 4 (retry / mark-succeeded).
- Hoàn xong payment **vẫn giữ `DUPLICATE`** (chỉ gắn `refundId`), để mọi chỗ tìm payment đã trả của booking
  (`SUCCESS`/`REFUNDED`) luôn ra payment thật. Nhật ký: `DUPLICATE_PAYMENT_REFUNDED`.
- Tìm payment trùng còn nợ khách: `GET /api/admin/payments?status=DUPLICATE&refunded=false`
  (`refunded=true` là đã có `refundId`).

## 5. Cấu hình (`payment-service`)

| Biến môi trường | Mặc định | Ý nghĩa |
|---|---|---|
| `VNPAY_REFUND_URL` | `https://sandbox.vnpayment.vn/merchant_webapi/api/transaction` | Endpoint hoàn tiền |
| `VNPAY_REFUND_VERIFY_RESPONSE` | `true` | Kiểm tra chữ ký phản hồi; chỉ tắt khi định dạng thực tế khác tài liệu và đã đối chiếu thủ công |
| `vnpay.refund-ip-addr` | `127.0.0.1` | `vnp_IpAddr` gửi lên |
| `vnpay.http.connect-timeout-ms` / `read-timeout-ms` | `3000` / `15000` | Hết giờ = kết quả `UNKNOWN` |

DB: bảng `refunds` mới và cột `payments.provider_create_date` (do `ddl-auto: update` tự tạo ở dev). VNPay đòi lại đúng
`vnp_CreateDate` của giao dịch gốc nên giá trị này được lưu lúc tạo link thanh toán. Payment tạo **trước** khi có cột này suy
ra từ `created_at` (có thể lệch vài giây và bị VNPay từ chối, khi đó refund `FAILED` để xử lý tay).

## 6. Thanh toán đến muộn / mất ghế: hoàn toàn bộ tự động

Khách có thể trả tiền thành công **sau khi** booking đã `CANCELLED`/`EXPIRED` (đóng tab rồi IPN/job đối soát về muộn, trả bằng link cũ...), hoặc trả đúng hạn nhưng ghế đã bị người khác lấy. Trước đây `confirmPayment` chỉ ném lỗi và ghi log, tiền kẹt lại. Nay:

- `BookingConfirmationService.confirmPayment` ném `PaidBookingNotConfirmableException` (là `BusinessException`) khi payment `SUCCESS` mà booking không xác nhận được: booking `CANCELLED`/`EXPIRED` **và `paymentId` chưa được gán** (booking chưa từng được xác nhận), hoặc `confirmBooked` báo hết ghế.
- `PaymentSettlementService.settle` (không trong transaction DB) bắt lỗi đó và gọi `BookingRefundService.refundUnfulfillablePayment`: **hoàn toàn bộ** số đã trả, không áp chính sách hoàn vé (lỗi không thuộc về khách), `requestedBy = system`. Cả đường Kafka (`PaymentEventConsumer`), đường HTTP `confirm-payment` của payment-service và việc tự đối soát khi đọc booking đều đi qua `settle`.
- **Idempotent:** payment-service chỉ nhận một refund cho mỗi payment, nên Kafka + HTTP gọi lặp không hoàn hai lần. Payment đã `REFUNDED` hoặc không phải `SUCCESS` thì bỏ qua.
- **Không hoàn nhầm:** booking đã được xác nhận rồi mới huỷ (có `paymentId`) và đã xử lý hoàn vé theo chính sách thì event gửi lại **không** bị hoàn thêm. Hai trường hợp này phân biệt bằng `paymentId`.
- Lỗi gọi payment-service nổi lên: Kafka retry (3 lần, rồi message sang dead letter topic `payment.transaction.succeeded.dlt`); refund `FAILED`/`PENDING` được log `ERROR` và xử lý theo mục 4.
- Booking mất ghế vẫn `PENDING` cho đến hết hạn (không còn `SUCCESS` nên `expireIfStale` xử lý được, nhả ghế).
- Chưa kiểm chứng với VNPay thật, giống mục 7 bên dưới.

## 7. Giới hạn đã biết

- **Chưa kiểm chứng với VNPay thật.** Thứ tự trường để ký, endpoint, `vnp_TransactionType` (`02` toàn phần / `03` một phần),
  và cách xử lý yêu cầu trùng đều lấy từ tài liệu/thư viện công khai. Sandbox của VNPay **hạn chế hoàn tiền** và cần VNPay mở
  cho merchant. Test hiện có (và E2E với cổng VNPay giả) chứng minh code nhất quán với tài liệu, không chứng minh VNPay thật chấp nhận.
- Hỗ trợ **VNPay** và **Razorpay** (xem phần "Hoàn tiền Razorpay" cuối tài liệu). Payment Razorpay tạo trước khi có số quy đổi tiền tệ: refund ghi nhận rồi `FAILED`, hoàn tay.
- Tự hoàn khi **khách huỷ**, khi **thanh toán không thể thực hiện** (mục 6) và khi **hãng huỷ chuyến** (mục 9). Chưa tự hoàn khi đổi vé.
- Email huỷ booking (kèm số tiền hoàn) do notification-service gửi, xem `notification-service.md`; chưa có audit log riêng ngoài bảng `refunds`.
- Số tiền dùng `Double` (VND nguyên) theo quyết định hiện tại của dự án.

## 8. Hoàn tiền Razorpay

Payment Razorpay thu INR (số đã quy đổi từ VND lúc tạo link, xem `docs/features/payment-service.md`), nên hoàn **theo tỷ lệ trên số INR đã thu** chứ không quy đổi lại theo tỷ giá hôm nay: hoàn toàn bộ trả đúng số INR đã thu, hoàn một phần trả `đã thu × (VND hoàn / VND đã trả)`. Phân loại kết quả như VNPay: HTTP 4xx (kể cả `BAD_REQUEST_ERROR`) là `REJECTED` (chưa hoàn, retry tự do); 5xx/timeout/lỗi mạng là `UNKNOWN` (tiền có thể đã hoàn: admin xác nhận ở cổng rồi retry với `confirmNotRefunded=true`). Đã thử với Razorpay test mode: payment không tồn tại trả 404 và được xếp `REJECTED`; chưa thử hoàn một payment đã capture thật.

## 9. Hãng huỷ chuyến: huỷ booking và hoàn toàn bộ tự động

Khi owner/admin đặt trạng thái một chuyến (`FlightInstance`) sang `CANCELLED`, flight-ops-service phát `flight.instance.cancelled` (cả khi chuyến đã `CANCELLED` mà được lưu lại, để chạy lại việc dọn dở). Chuyến đã khởi hành thì bị từ chối huỷ.

booking-service (`FlightEventConsumer` → `FlightCancellationService`):

1. `register`: ghi bản ghi `cancelled_flight_instances` (bền vững, idempotent) trước khi làm gì khác.
2. `process`: lấy mọi booking `PENDING`/`CONFIRMED` của chuyến, nạp payment theo lô, rồi từng booking một: booking `CONFIRMED` được **hoàn toàn bộ số đã trả** (`refundUnfulfillablePayment`, `requestedBy = system`, **không** áp `RefundPolicy` vì lỗi không thuộc về khách), sau đó huỷ booking + vé và nhả ghế; booking `PENDING` chỉ huỷ và nhả ghế. Khách nhận email huỷ (kèm hoàn tiền).
3. Hoàn tiền **trước**, huỷ **sau**, giống huỷ do khách. Một booking lỗi không chặn các booking khác; còn booking lỗi thì bản ghi chuyến chưa đánh dấu xong.
4. `FlightCancellationSweeper` (mặc định mỗi 60s, lô 20 chuyến, `BOOKING_FLIGHT_CANCELLATION_SWEEP_ENABLED`) làm tiếp các chuyến còn dở và im lặng quá 2 phút, nên consumer không phải ném lỗi ra Kafka.
- Nếu hoàn tiền trả `FAILED`/`PENDING` thì booking **vẫn bị huỷ** (khách không được còn vé hiệu lực); khoản hoàn dở đã có bản ghi ở payment-service để admin retry theo mục 4.
- Cần chạy migration `docker/mysql/migrations/008-cancelled-flight-instances.sql` trên DB đã có.

## Thống kê thu tiền

`GET /api/admin/payments/stats?days=30` (chỉ admin) trả `daily`: tổng `amount` (VND) và số payment `SUCCESS` hoặc `REFUNDED` theo ngày tạo, giờ `admin.stats.zone` (mặc định Asia/Ho_Chi_Minh). Không tính `DUPLICATE`. `days` 1 đến 90.
