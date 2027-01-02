package com.nitditto.config;

import com.nitditto.enums.UserRole;
import org.springframework.cloud.gateway.server.mvc.filter.LoadBalancerFilterFunctions;
import org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions;
import org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.function.RequestPredicates;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Mỗi service đúng một route (path → service); quyền của mọi route nằm ở bảng {@link AccessPolicy}.
 * Gateway chỉ kiểm tra role — quyền sở hữu bản ghi (owner A sửa dữ liệu của owner B) thuộc về
 * service nghiệp vụ, đối chiếu qua X-User-Id.
 */
@Configuration
public class RouteConfig {

    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String USER_EMAIL_HEADER = "X-User-Email";
    private static final String USER_ROLES_HEADER = "X-User-Roles";
    private static final String OWNER_ROLE = UserRole.ROLE_AIRLINE_OWNER.name();
    private static final String ADMIN_ROLE = UserRole.ROLE_SYSTEM_ADMIN.name();
    private static final String STAFF_ROLE = UserRole.ROLE_AIRLINE_STAFF.name();
    private static final String AIRLINE_ID_HEADER = "X-Airline-Id";
    private static final String ACTING_STAFF_HEADER = "X-Acting-Staff-Id";
    private static final Logger STAFF_AUDIT = LoggerFactory.getLogger("audit.staff-act");


    private final JwtUtil jwtUtil;
    private final ActingAdmin actingAdmin;
    private final TokenVersions tokenVersions;

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    // false (mặc định): gateway là điểm vào của Internet nên IP khách = địa chỉ của kết nối TCP, bỏ qua mọi X-Forwarded-For
    // client tự gửi (chống giả IP). true: gateway đứng sau reverse proxy tin cậy (nginx...) đã ghi X-Forwarded-For; lấy địa chỉ đầu.
    private final boolean trustForwardedFor;

    public RouteConfig(final JwtUtil jwtUtil, final ActingAdmin actingAdmin, final TokenVersions tokenVersions,
            @org.springframework.beans.factory.annotation.Value("${gateway.client-ip.trust-forwarded-for:false}")
            final boolean trustForwardedFor) {
        this.jwtUtil = jwtUtil;
        this.actingAdmin = actingAdmin;
        this.tokenVersions = tokenVersions;
        this.trustForwardedFor = trustForwardedFor;
    }

    @Bean
    public RouterFunction<ServerResponse> authRoutes() {
        return GatewayRouterFunctions.route("auth-routes")
                .route(RequestPredicates.path("/auth/**"), HandlerFunctions.http())
                .before(request -> this.withClientIp(this.stripIdentityHeaders(request)))
                .filter(LoadBalancerFilterFunctions.lb("user-service"))
                .build();
    }

    @Bean
    public RouterFunction<ServerResponse> userServiceRoutes() {
        return this.route("user-service-core-routes", "user-service", "/api/users/**",
                "/api/admin/audit/**");
    }

    @Bean
    public RouterFunction<ServerResponse> locationServiceRoutes() {
        return this.route("location-service-routes", "location-service", "/api/cities/**", "/api/airports/**",
                "/api/admin/airports/**", "/api/admin/cities/**");
    }

    @Bean
    public RouterFunction<ServerResponse> airlineCoreServiceRoutes() {
        return this.route("airline-core-routes", "airline-core-service", "/api/airlines/**", "/api/aircrafts/**",
                "/api/admin/airlines/**");
    }

    @Bean
    public RouterFunction<ServerResponse> seatServiceRoutes() {
        return this.route("seat-service-routes", "seat-service",
                "/api/cabin-classes/**", "/api/seat-maps/**", "/api/seats/**",
                "/api/seat-instances/**", "/api/flight-instance-cabins/**", "/api/aircraft-seat-templates/**",
                "/api/admin/seats/**");
    }

    @Bean
    public RouterFunction<ServerResponse> flightOpsServiceRoutes() {
        return this.route("flight-ops-routes", "flight-ops-service",
                "/api/flights/**", "/api/flight-instances/**", "/api/flight-schedules/**",
                "/api/admin/flight-instances/**");
    }

    @Bean
    public RouterFunction<ServerResponse> pricingServiceRoutes() {
        return this.route("pricing-service-routes", "pricing-service",
                "/api/fares/**", "/api/fare-rules/**", "/api/baggage-policies/**");
    }

    @Bean
    public RouterFunction<ServerResponse> ancillaryServiceRoutes() {
        return this.route("ancillary-service-routes", "ancillary-service",
                "/api/meals/**", "/api/ancillaries/**", "/api/insurance-coverages/**",
                "/api/flight-meals/**", "/api/flight-cabin-ancillaries/**", "/api/flight-extras/**");
    }

    @Bean
    public RouterFunction<ServerResponse> notificationServiceRoutes() {
        return this.route("notification-service-routes", "notification-service", "/api/admin/notifications/**");
    }

    @Bean
    public RouterFunction<ServerResponse> bookingServiceRoutes() {
        return this.route("booking-service-routes", "booking-service", "/api/bookings/**",
                "/api/admin/bookings/**", "/api/admin/ops/outbox/**");
    }

    @Bean
    public RouterFunction<ServerResponse> paymentServiceRoutes() {
        return this.route("payment-service-routes", "payment-service", "/api/payments/**",
                "/api/admin/payments/**", "/api/admin/refunds/**", "/api/admin/wallets/**");
    }

    private RouterFunction<ServerResponse> route(final String routeId, final String serviceId, final String... paths) {
        final RouterFunctions.Builder builder = GatewayRouterFunctions.route(routeId);
        for (final String path : paths) {
            builder.route(RequestPredicates.path(path), HandlerFunctions.http());
        }
        return builder.before(request -> this.withClientIp(this.authorize(request)))
                .filter(LoadBalancerFilterFunctions.lb(serviceId))
                .build();
    }

    /**
     * Quyền theo {@link AccessPolicy}: công khai thì xoá danh tính client tự gửi; còn lại xác thực JWT (401)
     * rồi xét role (403).
     */
    private ServerRequest authorize(final ServerRequest request) {
        final Optional<AccessPolicy.Access> access = AccessPolicy.resolve(request.method(), request.path());
        if (access.isPresent() && access.get() == AccessPolicy.Access.PUBLIC) {
            return this.stripIdentityHeaders(request);
        }
        final ServerRequest authenticated = this.jwtAuthFilter(request);
        if (access.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "access denied");
        }
        final Set<UserRole> roles = access.get().roles();
        final ServerRequest permitted = roles.isEmpty() ? authenticated : this.requireAnyRole(authenticated, roles);
        return switch (access.get()) {
            case OWNER_OR_ACTING_ADMIN -> this.actAsOwnerIfAdmin(request, permitted);
            case OWNER_WITH_AIRLINE -> this.withOwnerAirline(permitted);
            default -> this.actAsOwnerIfStaff(request, permitted);
        };
    }

    private ServerRequest withOwnerAirline(final ServerRequest authenticated) {
        final UUID airlineId = this.actingAdmin.airlineOfOwner(
                UUID.fromString(authenticated.headers().firstHeader(USER_ID_HEADER)));
        return ServerRequest.from(authenticated).headers(headers -> headers.set(AIRLINE_ID_HEADER,
                airlineId.toString())).build();
    }

    /**
     * Nhân viên gọi vào dữ liệu của hãng: chuyển tiếp như chủ hãng của họ, giống {@link #actAsOwnerIfAdmin}, để mọi kiểm
     * tra sở hữu ở service chạy nguyên. Thao tác nhân viên được làm đã giới hạn bằng role ở AccessPolicy.
     */
    private ServerRequest actAsOwnerIfStaff(final ServerRequest original, final ServerRequest authenticated) {
        if (!this.rolesOf(authenticated).contains(STAFF_ROLE) || !AccessPolicy.isAirlineScoped(original.path())) {
            return authenticated;
        }
        final String airlineHeader = authenticated.headers().firstHeader(AIRLINE_ID_HEADER);
        if (airlineHeader == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "staff has no airline");
        }
        final String staffId = authenticated.headers().firstHeader(USER_ID_HEADER);
        final UUID ownerId = this.actingAdmin.ownerOfAirline(UUID.fromString(airlineHeader));
        if (original.method() != HttpMethod.GET) {
            STAFF_AUDIT.info("staff={} acts on airline={} owner={} {} {}", staffId, airlineHeader, ownerId,
                    original.method().name(), original.path());
        }
        return ServerRequest.from(authenticated).headers(headers -> {
            headers.set(USER_ID_HEADER, ownerId.toString());
            headers.set(USER_ROLES_HEADER, OWNER_ROLE);
            headers.set(ACTING_STAFF_HEADER, staffId);
        }).build();
    }

    private Set<String> rolesOf(final ServerRequest request) {
        return Set.copyOf(Arrays.stream(request.headers().firstHeader(USER_ROLES_HEADER).split(","))
                .map(String::trim).toList());
    }

    /** Admin (không phải chủ hãng) sửa/xoá hộ: đổi danh tính chuyển tiếp thành chủ hãng đích, giữ admin ở header riêng. */
    private ServerRequest actAsOwnerIfAdmin(final ServerRequest original, final ServerRequest authenticated) {
        final Set<String> roles = Set.copyOf(Arrays.stream(authenticated.headers().firstHeader(USER_ROLES_HEADER)
                .split(",")).map(String::trim).toList());
        if (!roles.contains(ADMIN_ROLE) || roles.contains(OWNER_ROLE)) {
            return authenticated;
        }
        final UUID adminId = UUID.fromString(authenticated.headers().firstHeader(USER_ID_HEADER));
        final UUID ownerId = this.actingAdmin.resolveOwner(adminId,
                original.headers().firstHeader(ActingAdmin.AIRLINE_HEADER), original.method().name(), original.path());
        return ServerRequest.from(authenticated).headers(headers -> {
            headers.set(USER_ID_HEADER, ownerId.toString());
            headers.set(USER_ROLES_HEADER, OWNER_ROLE);
            headers.set(ActingAdmin.ADMIN_HEADER, adminId.toString());
        }).build();
    }

    private ServerRequest jwtAuthFilter(final ServerRequest request) {
        final String authHeader = request.headers().firstHeader(JwtConstant.JWT_HEADER);
        if (authHeader == null || !authHeader.startsWith(JwtConstant.TOKEN_PREFIX)) {
            throw new UnauthorizedException("missing or invalid authorization token");
        }
        final String token = authHeader.substring(JwtConstant.TOKEN_PREFIX.length());

        // verify + lấy danh tính một lần; token thiếu/sai kiểu claim cũng bị từ chối, không forward "null"
        final JwtUtil.Identity identity = this.jwtUtil.parseIdentity(token)
                .orElseThrow(() -> new UnauthorizedException("invalid or expired JWT token"));
        if (!this.tokenVersions.isCurrent(identity.userId(), identity.tokenVersion())) {
            throw new UnauthorizedException("this session is no longer valid, sign in again");
        }
        final String email = identity.email();
        final String authorities = identity.authorities();
        final UUID userId = identity.userId();

        // set (không add) để ghi đè header X-User-* mà client có thể tự gửi kèm
        return ServerRequest.from(request)
                .headers(headers -> {
                    headers.set(USER_ID_HEADER, String.valueOf(userId));
                    headers.set(USER_EMAIL_HEADER, email);
                    headers.set(USER_ROLES_HEADER, authorities);
                    // chỉ gateway được đặt X-Acting-Admin-Id (actAsOwnerIfAdmin); header client tự gửi không đi tiếp
                    headers.remove(ActingAdmin.ADMIN_HEADER);
                    headers.remove(ActingAdmin.AIRLINE_HEADER);
                    headers.remove(ACTING_STAFF_HEADER);
                    if (identity.airlineId() == null) {
                        headers.remove(AIRLINE_ID_HEADER);
                    } else {
                        headers.set(AIRLINE_ID_HEADER, identity.airlineId().toString());
                    }
                }).build();
    }

    /**
     * Ghi đè {@code X-Forwarded-For} bằng IP thật của khách để service phía sau (payment-service: vnp_IpAddr) dùng. Luôn
     * {@code set} (không {@code add}) nên giá trị client tự gửi không bao giờ đi tiếp trừ khi {@code trustForwardedFor}.
     */
    ServerRequest withClientIp(final ServerRequest request) {
        final String ip = this.clientIpOf(request);
        return ServerRequest.from(request).headers(headers -> {
            if (ip == null) {
                headers.remove(FORWARDED_FOR);
            } else {
                headers.set(FORWARDED_FOR, ip);
            }
        }).build();
    }

    private String clientIpOf(final ServerRequest request) {
        if (this.trustForwardedFor) {
            final String forwarded = request.headers().firstHeader(FORWARDED_FOR);
            if (forwarded != null) {
                final String first = forwarded.split(",", 2)[0].trim();
                if (ClientIpFormat.isIpLiteral(first)) {
                    return first;
                }
            }
        }
        return request.remoteAddress().map(address -> address.getAddress() == null ? null
                : address.getAddress().getHostAddress()).orElse(null);
    }

    private ServerRequest stripIdentityHeaders(final ServerRequest request) {
        return ServerRequest.from(request)
                .headers(headers -> {
                    headers.remove(USER_ID_HEADER);
                    headers.remove(USER_EMAIL_HEADER);
                    headers.remove(USER_ROLES_HEADER);
                    headers.remove(ActingAdmin.ADMIN_HEADER);
                    headers.remove(ActingAdmin.AIRLINE_HEADER);
                    headers.remove(ACTING_STAFF_HEADER);
                    headers.remove(AIRLINE_ID_HEADER);
                }).build();
    }

    private ServerRequest requireAnyRole(final ServerRequest request, final Set<UserRole> allowedRoles) {
        final String roles = request.headers().firstHeader(USER_ROLES_HEADER);
        if (roles != null) {
            final Set<String> granted = Set.copyOf(Arrays.stream(roles.split(",")).map(String::trim).toList());
            for (final UserRole allowed : allowedRoles) {
                if (granted.contains(allowed.name())) {
                    return request;
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "access denied, required one of roles: " + allowedRoles);
    }
}
