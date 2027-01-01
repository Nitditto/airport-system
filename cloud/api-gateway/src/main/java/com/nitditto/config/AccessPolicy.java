package com.nitditto.config;

import com.nitditto.enums.UserRole;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpMethod;

/**
 * Bảng quyền duy nhất của gateway: luật khai báo theo thứ tự, luật đầu tiên khớp thắng, không khớp luật nào = từ chối.
 * Thêm endpoint/role mới = thêm dòng ở đây (kèm ca allow/deny trong AccessPolicyTest), không viết thêm nhánh if.
 * Gateway chỉ quyết định role; quyền sở hữu bản ghi vẫn ở *ServiceImpl (X-User-Id).
 */
final class AccessPolicy {

    /** Ai được gọi. {@link #roles} rỗng = mọi người dùng đã đăng nhập. */
    enum Access {
        PUBLIC(),
        AUTHENTICATED(),
        OWNER(UserRole.ROLE_AIRLINE_OWNER),
        /** Gateway tra hãng của chủ hãng và gắn {@code X-Airline-Id}. */
        OWNER_WITH_AIRLINE(UserRole.ROLE_AIRLINE_OWNER),
        OWNER_OR_STAFF(UserRole.ROLE_AIRLINE_OWNER, UserRole.ROLE_AIRLINE_STAFF),
        MEMBER_OR_ADMIN(UserRole.ROLE_AIRLINE_OWNER, UserRole.ROLE_AIRLINE_STAFF, UserRole.ROLE_SYSTEM_ADMIN),
        /** Admin phải khai {@code X-Acting-Airline-Id}; gateway đóng vai chủ hãng đó (xem {@link ActingAdmin}). */
        OWNER_OR_ACTING_ADMIN(UserRole.ROLE_AIRLINE_OWNER, UserRole.ROLE_SYSTEM_ADMIN),
        ADMIN(UserRole.ROLE_SYSTEM_ADMIN);

        private final Set<UserRole> roles;

        Access(final UserRole... roles) {
            this.roles = Set.of(roles);
        }

        Set<UserRole> roles() {
            return this.roles;
        }
    }

    record Rule(Set<HttpMethod> methods, Pattern path, Access access) {

        boolean matches(final HttpMethod method, final String path) {
            return (this.methods.isEmpty() || this.methods.contains(method)) && this.path.matcher(path).matches();
        }
    }

    private static final Set<HttpMethod> ANY = Set.of();
    private static final Set<HttpMethod> GET = Set.of(HttpMethod.GET);
    private static final Set<HttpMethod> POST = Set.of(HttpMethod.POST);
    private static final Set<HttpMethod> PATCH = Set.of(HttpMethod.PATCH);
    private static final Set<HttpMethod> EDIT = Set.of(HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE);
    private static final Set<HttpMethod> READ = Set.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS);
    private static final Set<HttpMethod> WRITE =
            Set.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE);

    // Dữ liệu cấu hình của hãng: đọc cần đăng nhập, tạo mới chỉ OWNER, sửa/xoá OWNER hoặc admin đóng vai chủ hãng
// (ActingAdmin): mọi service xác định hãng từ X-User-Id của chủ hãng nên gateway đổi X-User-Id sang chủ hãng đích.
    private static final String AIRLINE_DATA = "/api/(airlines|aircrafts|cabin-classes|seat-maps|seats|seat-instances"
            + "|flight-instance-cabins|flights|flight-instances|flight-schedules|fares|fare-rules|baggage-policies"
            + "|meals|ancillaries|insurance-coverages|flight-meals|flight-cabin-ancillaries|flight-extras|aircraft-seat-templates)(/.*)?";

    /**
     * Thứ tự quan trọng: ngoại lệ hẹp (công khai, nội bộ chỉ ADMIN, ghi của khách) đứng trước luật chung của từng nhóm.
     * PUBLIC so trên path GỐC (xem {@link #resolve}); còn lại so trên path đã chuẩn hoá.
     */
    static final List<Rule> RULES = List.of(
            // --- Công khai: khách chưa đăng nhập tìm chuyến. Thêm dòng ở đây là quyết định bảo mật.
            rule(GET, "/api/airports(/[^/]+|/city/[^/]+)?/?", Access.PUBLIC),
            rule(GET, "/api/flight-instances/search/?", Access.PUBLIC),
            rule(GET, "/api/flights/search/?", Access.PUBLIC),
            rule(GET, "/api/flights/fare-calendar/?", Access.PUBLIC),
            rule(GET, "/api/cabin-classes/aircraft/[^/]+/?", Access.PUBLIC),
            rule(POST, "/api/fares/search/?", Access.PUBLIC),
            rule(GET, "/api/payments/check-payment-vnpay/?", Access.PUBLIC),
            // IPN của VNPay (server gọi server, không có JWT): payment-service kiểm chữ ký trước khi làm gì.
            rule(GET, "/api/payments/vnpay-ipn/?", Access.PUBLIC),
            // Tra cứu booking không đăng nhập: luôn trả cùng một kết quả, chỉ gửi link về email liên hệ của booking.
            rule(POST, "/api/bookings/lookup(/view)?/?", Access.PUBLIC),

            // --- Đọc theo lô.
            // POST nhưng bản chất là đọc (n-plus-one-batching.md); đứng trước luật ghi quản trị (airports).
            // Liệt kê từng resource: wildcard sẽ mở batch-by-ids của service sau này
            // mà chưa ai xét dữ liệu trả về có được lộ cho khách không.
            rule(POST, "/api/(airlines|aircrafts|airports|flight-instances|fares|seat-instances|flight-meals"
                    + "|flight-cabin-ancillaries)/batch-by-ids", Access.AUTHENTICATED),

            // --- Quản trị.
            rule(GET, "/api/airlines", Access.ADMIN),
            rule(GET, "/api/airlines/admin", Access.MEMBER_OR_ADMIN),
            // Chủ hãng quản lý nhân viên của hãng mình; phải đứng trước luật chung /api/users.
            rule(ANY, "/api/users/airline-staff(/.*)?", Access.OWNER_WITH_AIRLINE),
            // Quản lý tài khoản; phải đứng trước luật chung /api/users (AUTHENTICATED).
            rule(ANY, "/api/admin(/.*)?", Access.ADMIN),
            rule(GET, "/api/users", Access.ADMIN),
            rule(POST, "/api/users", Access.ADMIN),
            rule(POST, "/api/users/[^/]+/password-reset", Access.ADMIN),
            rule(POST, "/api/users/batch-by-ids", Access.ADMIN),
            rule(PATCH, "/api/users/[^/]+/(status|role)", Access.ADMIN),
            // Cabin của chuyến do seat-service tự sinh từ Kafka, không lưu hãng sở hữu.
            rule(WRITE, "/api/flight-instance-cabins(/.*)?", Access.ADMIN),
            rule(WRITE, "/api/(cities|airports)(/.*)?", Access.ADMIN),

            // --- Ghi của khách (ownership kiểm ở service).
            rule(POST, "/api/seat-instances/(hold|release)", Access.AUTHENTICATED),
            // Check-in tại quầy / boarding: chủ hãng hoặc nhân viên hãng, service kiểm vé thuộc hãng của họ.
            rule(POST, "/api/bookings/airline/tickets/[^/]+/(check-in|board)/?", Access.OWNER_OR_STAFF),
            // Doanh thu của hãng: nhân viên không xem.
            rule(GET, "/api/bookings/airline/report/?", Access.OWNER),
            rule(GET, "/api/flight-instances/load-factor/?", Access.OWNER),

            // --- Luật chung theo nhóm.
            rule(ANY, "/api/(users|bookings|payments)(/.*)?", Access.AUTHENTICATED),
            rule(READ, "/api/(cities|airports)(/.*)?", Access.AUTHENTICATED),
            rule(READ, AIRLINE_DATA, Access.AUTHENTICATED),
            // Admin chỉ sửa/xoá hộ hãng (khai hãng đích); tạo mới vẫn chỉ chủ hãng.
            // Ký link upload ảnh là một phần của việc sửa hồ sơ/món ăn.
            rule(POST, "/api/(airlines/logo-upload|meals/image-upload)", Access.OWNER_OR_ACTING_ADMIN),
            rule(EDIT, AIRLINE_DATA, Access.OWNER_OR_ACTING_ADMIN),
            rule(WRITE, AIRLINE_DATA, Access.OWNER));

    private AccessPolicy() {
    }

    private static Rule rule(final Set<HttpMethod> methods, final String regex, final Access access) {
        return new Rule(methods, Pattern.compile("^" + regex + "$"), access);
    }

    /**
     * Quyền của request; rỗng = không luật nào cho phép (từ chối). Path bất thường ({@code ..}, {@code //}, {@code %},
     * {@code /./}) có thể được service phía sau hiểu thành đường dẫn khác nên không bao giờ khớp luật nào.
     */
    static Optional<Access> resolve(final HttpMethod method, final String rawPath) {
        if (isNonCanonical(rawPath)) {
            return Optional.empty();
        }
        final String path = canonical(rawPath);
        for (final Rule rule : RULES) {
            final boolean matched = rule.access() == Access.PUBLIC
                    ? rule.matches(method, rawPath)
                    : rule.matches(method, path);
            if (matched) {
                return Optional.of(rule.access());
            }
        }
        return Optional.empty();
    }

    private static final Pattern AIRLINE_SCOPED = Pattern.compile("^(" + AIRLINE_DATA + "|/api/bookings/airline(/.*)?)$");

    /** Dữ liệu thuộc về một hãng: nhân viên gọi vào đây được chuyển tiếp như chủ hãng của họ (xem RouteConfig). */
    static boolean isAirlineScoped(final String rawPath) {
        return AIRLINE_SCOPED.matcher(canonical(rawPath)).matches();
    }

    static boolean isNonCanonical(final String rawPath) {
        return rawPath.contains("..") || rawPath.contains("//") || rawPath.contains("%")
                || rawPath.contains("/./") || rawPath.endsWith("/.");
    }

    /** Chuẩn hoá như Spring MVC phía sau: bỏ ;matrix, bỏ / cuối; chữ thường để biến thể hoa không lọt. */
    static String canonical(final String rawPath) {
        String path = rawPath.replaceAll(";[^/]*", "").toLowerCase(Locale.ROOT);
        while (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }
}
