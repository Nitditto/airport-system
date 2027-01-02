package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * E2E cho api-gateway: request thật đi qua JWT filter + route + load balancer tới một
 * downstream stub. Side effect được kiểm chứng ở phía stub (có nhận được request không,
 * nhận header danh tính nào) vì gateway không có database.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "jwt.secret=" + GatewayJwtE2ETest.SECRET,
        "gateway.cors.allowed-origins=http://localhost:3000",
        "eureka.client.enabled=false"
    })
class GatewayJwtE2ETest {

  static final String SECRET = "e2e-test-secret-e2e-test-secret-e2e-test-secret";
  private static final String OTHER_SECRET = "another-secret-another-secret-another-secret-1234";

  private static final String ROLE_ADMIN = "ROLE_SYSTEM_ADMIN";
  private static final String ROLE_USER = "ROLE_USER";
  private static final String ROLE_OWNER = "ROLE_AIRLINE_OWNER";
  private static final String ROLE_STAFF = "ROLE_AIRLINE_STAFF";

  // airline-core giả: GET /api/airlines/{id} trả chủ hãng cố định; hai id đặc biệt để thử 404 và lỗi tra cứu.
  private static final UUID ACTING_AIRLINE = UUID.fromString("00000000-0000-0000-0000-00000000a111");
  private static final UUID ACTING_OWNER = UUID.fromString("00000000-0000-0000-0000-00000000b222");
  private static final UUID MISSING_AIRLINE = UUID.fromString("00000000-0000-0000-0000-00000000a404");
  private static final UUID BROKEN_AIRLINE = UUID.fromString("00000000-0000-0000-0000-00000000a500");
  private static final String SPOOFED = "00000000-0000-0000-0000-0000000000aa";

  private static final List<StubRequest> RECEIVED = new CopyOnWriteArrayList<>();
  // userId -> tokenVersion user-service giả trả về; -1 = user-service lỗi; không có = không biết (cho qua).
  private static final java.util.Map<String, Integer> TOKEN_VERSIONS = new java.util.concurrent.ConcurrentHashMap<>();
  private static final HttpServer DOWNSTREAM = startDownstream();

  private final HttpClient client = HttpClient.newHttpClient();

  @Value("${local.server.port}")
  private int port;

  @DynamicPropertySource
  static void registerDownstream(final DynamicPropertyRegistry registry) {
    final String uri = "http://localhost:" + DOWNSTREAM.getAddress().getPort();
    for (final String service : List.of("user-service", "airline-core-service", "location-service",
        "flight-ops-service", "pricing-service", "seat-service", "payment-service", "booking-service")) {
      registry.add("spring.cloud.discovery.client.simple.instances." + service + "[0].uri",
          () -> uri);
    }
  }

  @AfterAll
  static void stopDownstream() {
    DOWNSTREAM.stop(0);
  }

  @BeforeEach
  void resetDownstream() {
    RECEIVED.clear();
  }

  @Nested
  @DisplayName("auth failures")
  class AuthFailures {

    @Test
    void missingToken_returns401_andNeverReachesDownstream() throws Exception {
      // Arrange + Act
      final HttpResponse<String> response = send("GET", "/api/airlines", null, Map.of(), null);

      // Assert
      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void malformedToken_returns401() throws Exception {
      final HttpResponse<String> response = send("GET", "/api/airlines", "abc.def.ghi", Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void expiredToken_returns401() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, SECRET, -60_000);

      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void tokenSignedWithOtherSecret_returns401() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, OTHER_SECRET, 60_000);

      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void tokenWithoutUserIdClaim_returns401_insteadOfForwardingNullIdentity() throws Exception {
      final long now = System.currentTimeMillis();
      final String token = Jwts.builder()
          .issuedAt(new Date(now - 1_000))
          .expiration(new Date(now + 60_000))
          .claim("email", "e2e@test.com")
          .claim("authorities", ROLE_ADMIN)
          .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
          .compact();

      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void tokenWithoutExpiration_returns401() throws Exception {
      final String token = Jwts.builder()
          .claim("email", "e2e@test.com")
          .claim("authorities", ROLE_ADMIN)
          .claim("userId", UUID.randomUUID().toString())
          .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
          .compact();

      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void tokenWithArrayAuthoritiesClaim_returns401_notServerError() throws Exception {
      final String token = Jwts.builder()
          .expiration(new Date(System.currentTimeMillis() + 60_000))
          .claim("email", "e2e@test.com")
          .claim("authorities", List.of(ROLE_ADMIN))
          .claim("userId", UUID.randomUUID().toString())
          .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
          .compact();

      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void tokenWithNonUuidUserId_returns401() throws Exception {
      final String token = Jwts.builder()
          .expiration(new Date(System.currentTimeMillis() + 60_000))
          .claim("email", "e2e@test.com")
          .claim("authorities", ROLE_ADMIN)
          .claim("userId", "not-a-uuid")
          .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
          .compact();

      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void routeToServiceWithoutInstances_withoutToken_returns401NotServerError() throws Exception {
      // ancillary-service không được đăng ký trong discovery của test này
      final HttpResponse<String> response = send("GET", "/api/meals/anything", null, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    void nonBearerAuthorizationHeader_returns401() throws Exception {
      final HttpResponse<String> response = send("GET", "/api/airlines", null,
          Map.of("Authorization", "Basic dXNlcjpwYXNz"), null);

      assertThat(response.statusCode()).isEqualTo(401);
    }
  }

  @Nested
  @DisplayName("forbidden roles")
  class ForbiddenRoles {

    @Test
    void userRole_cannotListAllAirlines() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void userRole_cannotCreateCity_evenThoughGenericLocationRouteMatches() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      final HttpResponse<String> response = send("POST", "/api/cities", token, Map.of(), "{}");

      assertThat(response.statusCode()).isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void userRole_cannotCreateAirport() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      final HttpResponse<String> response = send("POST", "/api/airports", token, Map.of(), "{}");

      assertThat(response.statusCode()).isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void spoofedRolesHeader_doesNotGrantAdminAccess() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      final HttpResponse<String> response = send("GET", "/api/airlines", token,
          Map.of("X-User-Roles", ROLE_ADMIN), null);

      assertThat(response.statusCode()).isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void roleWithAdminAsSubstring_isNotTreatedAsAdmin() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN + "_READONLY", SECRET, 60_000);

      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(403);
    }
  }

  @Nested
  @DisplayName("happy path")
  class HappyPath {

    @Test
    void admin_listsAirlines_andDownstreamReceivesIdentityFromToken() throws Exception {
      // Arrange
      final UUID adminId = UUID.randomUUID();
      final String token = token(adminId, ROLE_ADMIN, SECRET, 60_000);

      // Act
      final HttpResponse<String> response = send("GET", "/api/airlines", token, Map.of(), null);

      // Assert
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(RECEIVED).hasSize(1);
      final StubRequest forwarded = RECEIVED.get(0);
      assertThat(forwarded.path()).isEqualTo("/api/airlines");
      assertThat(forwarded.headers("X-User-Id")).containsExactly(adminId.toString());
      assertThat(forwarded.headers("X-User-Roles")).containsExactly(ROLE_ADMIN);
    }

    @Test
    void admin_createsCity_requestIsForwardedToLocationService() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000);

      final HttpResponse<String> response = send("POST", "/api/cities", token, Map.of(), "{}");

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(RECEIVED).hasSize(1);
      assertThat(RECEIVED.get(0).method()).isEqualTo("POST");
    }

    @Test
    void owner_getsOwnAirline_andSpoofedUserIdHeaderIsOverwritten() throws Exception {
      // Arrange
      final UUID ownerId = UUID.randomUUID();
      final String token = token(ownerId, ROLE_OWNER, SECRET, 60_000);

      // Act
      final HttpResponse<String> response = send("GET", "/api/airlines/admin", token,
          Map.of("X-User-Id", "11111111-1111-1111-1111-111111111111"), null);

      // Assert: downstream chỉ thấy đúng một giá trị — id lấy từ token
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(RECEIVED).hasSize(1);
      assertThat(RECEIVED.get(0).headers("X-User-Id")).containsExactly(ownerId.toString());
    }
  }

  @Nested
  @DisplayName("write method rules")
  class WriteRules {

    @Test
    void userRole_cannotUpdateOrDeleteLocationData() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      assertThat(send("PUT", "/api/cities/" + UUID.randomUUID(), token, Map.of(), "{}").statusCode())
          .isEqualTo(403);
      assertThat(send("DELETE", "/api/airports/" + UUID.randomUUID(), token, Map.of(), null).statusCode())
          .isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void userRole_cannotWriteAircraftsOrAirlines() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      assertThat(send("POST", "/api/aircrafts", token, Map.of(), "{}").statusCode()).isEqualTo(403);
      assertThat(send("DELETE", "/api/airlines/" + UUID.randomUUID(), token, Map.of(), null).statusCode())
          .isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void userRole_canReadWithJwtOnly() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      assertThat(send("GET", "/api/cities", token, Map.of(), null).statusCode()).isEqualTo(200);
      assertThat(send("GET", "/api/airlines/" + UUID.randomUUID(), token, Map.of(), null).statusCode())
          .isEqualTo(200);
    }

    @Test
    void userRole_canCallBatchByIds_becauseItIsARead() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      assertThat(send("POST", "/api/airlines/batch-by-ids", token, Map.of(), "[]").statusCode()).isEqualTo(200);
      assertThat(send("POST", "/api/aircrafts/batch-by-ids", token, Map.of(), "[]").statusCode()).isEqualTo(200);
    }

    @Test
    void batchByIdsExemption_doesNotApplyToNestedOrOtherPaths() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      assertThat(send("POST", "/api/airlines/x/batch-by-ids", token, Map.of(), "[]").statusCode())
          .isEqualTo(403);
      assertThat(send("PUT", "/api/airlines/batch-by-ids", token, Map.of(), "[]").statusCode())
          .isEqualTo(403);
    }

    @Test
    void owner_canWriteAircrafts_butNotLocationNorAirlineListing() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_OWNER, SECRET, 60_000);

      assertThat(send("POST", "/api/aircrafts", token, Map.of(), "{}").statusCode()).isEqualTo(200);
      assertThat(send("POST", "/api/cities", token, Map.of(), "{}").statusCode()).isEqualTo(403);
      assertThat(send("GET", "/api/airlines", token, Map.of(), null).statusCode()).isEqualTo(403);
    }

    @Test
    void owner_cannotChangeAirlineStatus() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_OWNER, SECRET, 60_000);
      final String id = UUID.randomUUID().toString();

      assertThat(send("POST", "/api/admin/airlines/" + id + "/approve", token, Map.of(), null).statusCode())
          .isEqualTo(403);
      assertThat(send("POST", "/api/admin/airlines/" + id + "/Suspend/", token, Map.of(), null).statusCode())
          .isEqualTo(403);
      assertThat(send("POST", "/api/admin/airlines/" + id + "/ban;x=1", token, Map.of(), null).statusCode())
          .isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void admin_canApproveAirlines() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000);

      assertThat(send("POST", "/api/admin/airlines/" + UUID.randomUUID() + "/approve", token, Map.of(), null)
          .statusCode()).isEqualTo(200);
    }

    @Test
    void admin_canUpdateCities_butCannotCreateAirlineData() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000);

      assertThat(send("PUT", "/api/cities/" + UUID.randomUUID(), token, Map.of(), "{}").statusCode())
          .isEqualTo(200);
      // Tạo mới dữ liệu hãng chỉ chủ hãng làm được, kể cả khi admin khai hãng đích.
      assertThat(send("POST", "/api/meals", token, Map.of("X-Acting-Airline-Id", ACTING_AIRLINE.toString()), "{}")
          .statusCode()).isEqualTo(403);
      assertThat(RECEIVED).hasSize(1);
    }

    @Test
    void admin_deletesAirlineData_asTheOwnerOfTheNamedAirline_andAdminIsKeptForAudit() throws Exception {
      final UUID adminId = UUID.randomUUID();
      final String token = token(adminId, ROLE_ADMIN, SECRET, 60_000);

      final HttpResponse<String> response = send("DELETE", "/api/aircrafts/" + UUID.randomUUID(), token,
          Map.of("X-Acting-Airline-Id", ACTING_AIRLINE.toString(), "X-User-Id", SPOOFED), null);

      assertThat(response.statusCode()).isEqualTo(200);
      final StubRequest forwarded = RECEIVED.get(RECEIVED.size() - 1);
      assertThat(forwarded.method()).isEqualTo("DELETE");
      assertThat(forwarded.headers("X-User-Id")).containsExactly(ACTING_OWNER.toString());
      assertThat(forwarded.headers("X-User-Roles")).containsExactly(ROLE_OWNER);
      assertThat(forwarded.headers("X-Acting-Admin-Id")).containsExactly(adminId.toString());
      assertThat(forwarded.headers("X-Acting-Airline-Id")).isEmpty();
    }

    @Test
    void admin_withoutNamingAnAirline_isRejectedBeforeReachingTheService() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000);

      assertThat(send("PUT", "/api/flights/" + UUID.randomUUID(), token, Map.of(), "{}").statusCode())
          .isEqualTo(400);
      assertThat(send("PUT", "/api/flights/" + UUID.randomUUID(), token,
          Map.of("X-Acting-Airline-Id", "not-a-uuid"), "{}").statusCode()).isEqualTo(400);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void admin_actingOnUnknownAirline_gets404_andLookupFailureFailsClosed() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000);

      assertThat(send("PUT", "/api/flights/" + UUID.randomUUID(), token,
          Map.of("X-Acting-Airline-Id", MISSING_AIRLINE.toString()), "{}").statusCode()).isEqualTo(404);
      assertThat(send("PUT", "/api/flights/" + UUID.randomUUID(), token,
          Map.of("X-Acting-Airline-Id", BROKEN_AIRLINE.toString()), "{}").statusCode()).isEqualTo(503);
      // chỉ có hai lời gọi tra cứu, không request ghi nào tới service
      assertThat(RECEIVED).allMatch(request -> request.method().equals("GET"));
    }

    @Test
    void owner_cannotUseTheActingHeaders() throws Exception {
      final UUID ownerId = UUID.randomUUID();
      final String token = token(ownerId, ROLE_OWNER, SECRET, 60_000);

      send("PUT", "/api/flights/" + UUID.randomUUID(), token,
          Map.of("X-Acting-Airline-Id", ACTING_AIRLINE.toString(), "X-Acting-Admin-Id", SPOOFED), "{}");

      assertThat(RECEIVED).hasSize(1);
      final StubRequest forwarded = RECEIVED.get(0);
      assertThat(forwarded.headers("X-User-Id")).containsExactly(ownerId.toString());
      assertThat(forwarded.headers("X-Acting-Airline-Id")).isEmpty();
      assertThat(forwarded.headers("X-Acting-Admin-Id")).isEmpty();
    }

    @Test
    void owner_canDeleteAircrafts() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_OWNER, SECRET, 60_000);

      assertThat(send("DELETE", "/api/aircrafts/" + UUID.randomUUID(), token, Map.of(), null).statusCode())
          .isEqualTo(200);
    }
  }

  @Nested
  @DisplayName("public routes")
  class PublicRoutes {

    @Test
    void unauthorizedResponse_carriesWwwAuthenticateBearer() throws Exception {
      final HttpResponse<String> response = send("GET", "/api/airlines", null, Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
    }

    @Test
    void corsPreflight_fromAllowedOrigin_isAnsweredWithoutToken() throws Exception {
      final HttpResponse<String> response = send("OPTIONS", "/api/flights", null, Map.of(
          "Origin", "http://localhost:3000",
          "Access-Control-Request-Method", "POST",
          "Access-Control-Request-Headers", "authorization,content-type"), null);

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains("http://localhost:3000");
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void corsPreflight_fromUnknownOrigin_isRejected() throws Exception {
      final HttpResponse<String> response = send("OPTIONS", "/api/flights", null, Map.of(
          "Origin", "http://evil.example",
          "Access-Control-Request-Method", "POST"), null);

      assertThat(response.statusCode()).isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void healthEndpoint_isReachableWithoutToken() throws Exception {
      final HttpResponse<String> response = send("GET", "/actuator/health", null, Map.of(), null);

      assertThat(response.statusCode()).isIn(200, 503);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void authRoute_isForwardedWithoutToken_andStripsClientIdentityHeaders() throws Exception {
      final HttpResponse<String> response = send("POST", "/auth/login", null,
          Map.of("X-User-Id", UUID.randomUUID().toString(), "X-User-Roles", ROLE_ADMIN), "{}");

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(RECEIVED).hasSize(1);
      final StubRequest forwarded = RECEIVED.get(0);
      assertThat(forwarded.headers("X-User-Id")).isEmpty();
      assertThat(forwarded.headers("X-User-Roles")).isEmpty();
      assertThat(forwarded.headers("X-User-Email")).isEmpty();
    }
  }

  @Nested
  @DisplayName("public reads (guest flight search)")
  class PublicReads {

    private static final String SPOOFED = "00000000-0000-0000-0000-0000000000aa";

    @Test
    void airportsList_isForwardedWithoutToken_andStripsSpoofedIdentity() throws Exception {
      final HttpResponse<String> response = send("GET", "/api/airports", null,
          Map.of("X-User-Id", SPOOFED, "X-User-Roles", ROLE_ADMIN), null);

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(RECEIVED).hasSize(1);
      assertThat(RECEIVED.get(0).headers("X-User-Id")).isEmpty();
      assertThat(RECEIVED.get(0).headers("X-User-Roles")).isEmpty();
    }

    @Test
    void flightInstanceSearch_cabinClassesByAircraft_andFareSearch_areForwardedWithoutToken() throws Exception {
      assertThat(send("GET", "/api/flight-instances/search?onDate=2027-01-01", null, Map.of(), null)
          .statusCode()).isEqualTo(200);
      assertThat(send("GET", "/api/flights/search?departureDate=2027-01-01", null, Map.of(), null)
          .statusCode()).isEqualTo(200);
      assertThat(send("GET", "/api/cabin-classes/aircraft/" + UUID.randomUUID(), null, Map.of(), null)
          .statusCode()).isEqualTo(200);
      assertThat(send("POST", "/api/fares/search?cabinClassId=" + UUID.randomUUID(), null, Map.of(), "[]")
          .statusCode()).isEqualTo(200);
      assertThat(RECEIVED).hasSize(4);
    }

    @Test
    void vnpayIpn_isForwardedWithoutToken_butOnlyForGet() throws Exception {
      final HttpResponse<String> response = send("GET", "/api/payments/vnpay-ipn?vnp_TxnRef=x", null,
          Map.of("X-User-Id", SPOOFED), null);

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(RECEIVED).hasSize(1);
      assertThat(RECEIVED.get(0).headers("X-User-Id")).isEmpty();
      assertThat(send("POST", "/api/payments/vnpay-ipn", null, Map.of(), "{}").statusCode()).isEqualTo(401);
      assertThat(send("GET", "/api/payments/vnpay-ipn/../initiate", null, Map.of(), null).statusCode()).isEqualTo(401);
    }

    @Test
    void aClientSuppliedXForwardedFor_isReplacedByTheRealPeerAddress_beforeReachingTheService() throws Exception {
      send("GET", "/api/airports", null, Map.of("X-Forwarded-For", "6.6.6.6"), null);

      assertThat(RECEIVED).hasSize(1);
      final List<String> forwarded = RECEIVED.get(0).headers("X-Forwarded-For");
      assertThat(forwarded).hasSize(1);
      assertThat(forwarded.get(0)).isIn("127.0.0.1", "0:0:0:0:0:0:0:1").isNotEqualTo("6.6.6.6");
    }

    @Test
    void writesOnPublicPaths_stillRequireAuthentication() throws Exception {
      assertThat(send("POST", "/api/airports", null, Map.of(), "{}").statusCode()).isEqualTo(401);
      assertThat(send("DELETE", "/api/airports/" + UUID.randomUUID(), null, Map.of(), null).statusCode())
          .isEqualTo(401);
      assertThat(send("POST", "/api/flight-instances/search", null, Map.of(), "{}").statusCode())
          .isEqualTo(401);
      assertThat(send("POST", "/api/flights/search", null, Map.of(), "{}").statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void neighbouringPaths_remainProtected() throws Exception {
      for (final String path : List.of("/api/flight-instances", "/api/flight-instances/" + UUID.randomUUID(),
          "/api/flights", "/api/flights/" + UUID.randomUUID(),
          "/api/cities", "/api/cabin-classes", "/api/cabin-classes/aircraft/" + UUID.randomUUID() + "/name/FIRST",
          "/api/fares", "/api/airports/../users/me")) {
        assertThat(send("GET", path, null, Map.of(), null).statusCode()).as(path).isEqualTo(401);
      }
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void invalidTokenOnPublicRoute_isIgnored_notRejected() throws Exception {
      final HttpResponse<String> response = send("GET", "/api/airports", "not-a-jwt", Map.of(), null);

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(RECEIVED.get(0).headers("X-User-Id")).isEmpty();
    }
  }

  @Nested
  @DisplayName("seat hold (customer-facing writes)")
  class SeatHold {

    @Test
    void userRole_canHoldAndReleaseSeats_andGatewayInjectsIdentity() throws Exception {
      final UUID userId = UUID.randomUUID();
      final String token = token(userId, ROLE_USER, SECRET, 60_000);

      assertThat(send("POST", "/api/seat-instances/hold", token, Map.of(), "{}").statusCode()).isEqualTo(200);
      assertThat(send("POST", "/api/seat-instances/release", token, Map.of(), "{}").statusCode()).isEqualTo(200);

      assertThat(RECEIVED).hasSize(2);
      assertThat(RECEIVED.get(0).headers("X-User-Id")).containsExactly(userId.toString());
    }

    @Test
    void ownerRole_cannotWriteFlightInstanceCabins_butCanRead() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_OWNER, SECRET, 60_000);
      final String id = UUID.randomUUID().toString();

      assertThat(send("POST", "/api/flight-instance-cabins", token, Map.of(), "{}").statusCode()).isEqualTo(403);
      assertThat(send("PUT", "/api/flight-instance-cabins/" + id, token, Map.of(), "{}").statusCode())
          .isEqualTo(403);
      assertThat(send("DELETE", "/api/flight-instance-cabins/" + id + ";x=1", token, Map.of(), null).statusCode())
          .isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
      assertThat(send("GET", "/api/flight-instance-cabins/" + id, token, Map.of(), null).statusCode())
          .isEqualTo(200);
    }

    @Test
    void holdWithoutToken_isRejected() throws Exception {
      assertThat(send("POST", "/api/seat-instances/hold", null, Map.of(), "{}").statusCode()).isEqualTo(401);
      assertThat(RECEIVED).isEmpty();
    }
  }

  @Nested
  @DisplayName("airline staff")
  class AirlineStaff {

    @Test
    void staff_readsAirlineData_andChecksIn_asTheOwnerOfTheirAirline() throws Exception {
      final UUID staffId = UUID.randomUUID();
      final String token = token(staffId, ROLE_STAFF, SECRET, 60_000, ACTING_AIRLINE);

      assertThat(send("GET", "/api/flights/airline", token, Map.of("X-User-Id", SPOOFED), null).statusCode())
          .isEqualTo(200);
      assertThat(send("POST", "/api/bookings/airline/tickets/" + UUID.randomUUID() + "/check-in", token,
          Map.of("X-Acting-Staff-Id", SPOOFED), null).statusCode()).isEqualTo(200);

      final List<StubRequest> forwarded = RECEIVED.stream()
          .filter(r -> !r.path().startsWith("/api/airlines/")).toList();
      assertThat(forwarded).hasSize(2);
      for (final StubRequest request : forwarded) {
        assertThat(request.headers("X-User-Id")).containsExactly(ACTING_OWNER.toString());
        assertThat(request.headers("X-User-Roles")).containsExactly(ROLE_OWNER);
        assertThat(request.headers("X-Acting-Staff-Id")).containsExactly(staffId.toString());
      }
    }

    @Test
    void staff_cannotEditAirlineData_norSeeRevenue_norManageStaff() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_STAFF, SECRET, 60_000, ACTING_AIRLINE);

      assertThat(send("POST", "/api/fares", token, Map.of(), "{}").statusCode()).isEqualTo(403);
      assertThat(send("PUT", "/api/flights/" + UUID.randomUUID(), token, Map.of(), "{}").statusCode())
          .isEqualTo(403);
      assertThat(send("GET", "/api/bookings/airline/report", token, Map.of(), null).statusCode()).isEqualTo(403);
      assertThat(send("GET", "/api/users/airline-staff", token, Map.of(), null).statusCode()).isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void staff_keepsOwnIdentity_outsideAirlineData() throws Exception {
      final UUID staffId = UUID.randomUUID();
      final String token = token(staffId, ROLE_STAFF, SECRET, 60_000, ACTING_AIRLINE);

      assertThat(send("GET", "/api/users/profile", token, Map.of(), null).statusCode()).isEqualTo(200);

      assertThat(RECEIVED).hasSize(1);
      assertThat(RECEIVED.get(0).headers("X-User-Id")).containsExactly(staffId.toString());
      assertThat(RECEIVED.get(0).headers("X-User-Roles")).containsExactly(ROLE_STAFF);
    }

    @Test
    void staffWithoutAirline_isRejectedOnAirlineData() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_STAFF, SECRET, 60_000);

      assertThat(send("GET", "/api/flights/airline", token, Map.of(), null).statusCode()).isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void owner_managingStaff_getsTheirAirlineFromTheGateway_notFromTheClient() throws Exception {
      final String token = token(ACTING_OWNER, ROLE_OWNER, SECRET, 60_000);

      assertThat(send("GET", "/api/users/airline-staff", token, Map.of("X-Airline-Id", SPOOFED), null)
          .statusCode()).isEqualTo(200);

      final StubRequest forwarded = RECEIVED.get(RECEIVED.size() - 1);
      assertThat(forwarded.path()).isEqualTo("/api/users/airline-staff");
      assertThat(forwarded.headers("X-Airline-Id")).containsExactly(ACTING_AIRLINE.toString());
    }

    @Test
    void ownerWithoutAirline_cannotManageStaff_andClientAirlineHeaderIsStripped() throws Exception {
      final String owner = token(UUID.randomUUID(), ROLE_OWNER, SECRET, 60_000);
      assertThat(send("GET", "/api/users/airline-staff", owner, Map.of(), null).statusCode()).isEqualTo(403);

      final String user = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);
      assertThat(send("GET", "/api/bookings", user, Map.of("X-Airline-Id", SPOOFED), null).statusCode())
          .isEqualTo(200);
      assertThat(RECEIVED.get(RECEIVED.size() - 1).headers("X-Airline-Id")).isEmpty();
    }
  }

  @Nested
  class PaymentInitiate {

    @Test
    void userRole_canStillVerifyAndListOwnPayments() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      assertThat(send("POST", "/api/payments/verify", token, Map.of(), "{}").statusCode()).isEqualTo(200);
      assertThat(send("GET", "/api/payments", token, Map.of(), null).statusCode()).isEqualTo(200);
    }

    @Test
    void userRole_cannotCallAnyRefundEndpoint_throughTheGateway() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);
      final UUID someRefund = UUID.randomUUID();

      assertThat(send("POST", "/api/admin/refunds/" + someRefund + "/retry", token, Map.of(), null)
          .statusCode()).isEqualTo(403);
      // GET danh sách cũng bị chặn: lộ trạng thái hoàn tiền của người khác
      assertThat(send("GET", "/api/admin/refunds", token, Map.of(), null).statusCode()).isEqualTo(403);
      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void airlineOwnerRole_cannotCallRefundEndpoints_either() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_OWNER, SECRET, 60_000);

      assertThat(RECEIVED).isEmpty();
    }

    @Test
    void admin_canCallRefundEndpoints() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000);

      assertThat(send("POST", "/api/admin/refunds/" + UUID.randomUUID() + "/retry", token, Map.of(), null)
          .statusCode()).isEqualTo(200);
      assertThat(send("GET", "/api/admin/refunds", token, Map.of(), null).statusCode()).isEqualTo(200);
    }

  }

  @Nested
  @DisplayName("internal routes")
  class InternalRoutes {

    @Test
    void internalPaths_areNeverForwarded_whateverTheRole() throws Exception {
      final String[] paths = {"/internal/seat-instances/free", "/internal/seat-instances/confirm-booked",
          "/internal/payments/initiate", "/internal/payments/refund", "/internal/payments/batch-by-ids",
          "/internal/bookings/" + UUID.randomUUID() + "/confirm-payment"};
      for (final String role : new String[] {ROLE_USER, ROLE_OWNER, ROLE_ADMIN}) {
        final String token = token(UUID.randomUUID(), role, SECRET, 60_000);
        for (final String path : paths) {
          assertThat(send("POST", path, token, Map.of(), "{}").statusCode()).isIn(403, 404);
        }
      }
      assertThat(send("POST", "/internal/payments/initiate", null, Map.of(), "{}").statusCode()).isIn(401, 403, 404);
      assertThat(RECEIVED).isEmpty();
    }
  }

  @Nested
  @DisplayName("booking routes")
  class BookingRoutes {

    @Test
    void userRole_canStillReadCancelAndListOwnBookings() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      assertThat(send("GET", "/api/bookings/" + UUID.randomUUID(), token, Map.of(), null).statusCode()).isEqualTo(200);
      assertThat(send("GET", "/api/bookings/user/history", token, Map.of(), null).statusCode()).isEqualTo(200);
      assertThat(send("PATCH", "/api/bookings/" + UUID.randomUUID() + "/cancel", token, Map.of(), null)
          .statusCode()).isEqualTo(200);
    }

    @Test
    void readingABooking_forwardsRolesFromTheToken_soACustomerCannotClaimAdminByHeader() throws Exception {
      // booking-service cho admin đọc mọi booking dựa vào X-User-Roles: gateway phải ghi đè giá trị client tự gửi.
      final String token = token(UUID.randomUUID(), ROLE_USER, SECRET, 60_000);

      send("GET", "/api/bookings/" + UUID.randomUUID(), token, Map.of("X-User-Roles", ROLE_ADMIN), null);

      assertThat(RECEIVED).hasSize(1);
      assertThat(RECEIVED.get(0).headers("X-User-Roles")).containsExactly(ROLE_USER);
    }

    @Test
    void readingABooking_asAdmin_forwardsTheAdminRoleFromTheToken() throws Exception {
      final String token = token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000);

      assertThat(send("GET", "/api/bookings/" + UUID.randomUUID(), token, Map.of(), null).statusCode()).isEqualTo(200);

      assertThat(RECEIVED.get(0).headers("X-User-Roles")).containsExactly(ROLE_ADMIN);
    }

    @Test
    void readingABooking_forwardsTheIdentityFromTheToken_notTheOneTheClientSent() throws Exception {
      // booking-service quyết định quyền đọc bằng X-User-Id: gateway phải ghi đè giá trị client tự gửi.
      final UUID callerId = UUID.randomUUID();
      final UUID victimId = UUID.randomUUID();
      final String token = token(callerId, ROLE_USER, SECRET, 60_000);

      send("GET", "/api/bookings/" + UUID.randomUUID(), token, Map.of("X-User-Id", victimId.toString()), null);

      assertThat(RECEIVED).hasSize(1);
      assertThat(RECEIVED.get(0).headers("X-User-Id")).containsExactly(callerId.toString());
    }
  }

  @Nested
  @DisplayName("file upload")
  class FileUpload {

    @Test
    void multipartCsv_reachesLocationServiceWithBodyAndBoundaryIntact() throws Exception {
      final String boundary = "e2e-boundary";
      final String body = "--" + boundary + "\r\n"
          + "Content-Disposition: form-data; name=\"file\"; filename=\"airports.csv\"\r\n"
          + "Content-Type: text/csv\r\n\r\n"
          + "iataCode,name,cityCode,timeZone\r\nHAN,Nội Bài,HAN,Asia/Ho_Chi_Minh\r\n"
          + "--" + boundary + "--\r\n";
      final HttpRequest request = HttpRequest.newBuilder(
              URI.create("http://localhost:" + GatewayJwtE2ETest.this.port + "/api/admin/airports/import"))
          .header("Authorization", "Bearer " + token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000))
          .header("Content-Type", "multipart/form-data; boundary=" + boundary)
          .POST(BodyPublishers.ofString(body, StandardCharsets.UTF_8))
          .build();

      final HttpResponse<String> response = GatewayJwtE2ETest.this.client.send(request, BodyHandlers.ofString());

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(RECEIVED).singleElement().satisfies(received -> {
        assertThat(received.path()).isEqualTo("/api/admin/airports/import");
        assertThat(received.headers("Content-Type")).singleElement().asString().contains("boundary=" + boundary);
        assertThat(received.body()).isEqualTo(body);
      });
    }
  }

  @Test
  void revokedToken_returns401_andNeverReachesDownstream() throws Exception {
    final UUID user = UUID.randomUUID();
    TOKEN_VERSIONS.put(user.toString(), 1);

    final HttpResponse<String> response = send("GET", "/api/users/profile", versioned(user, 0), Map.of(), null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(RECEIVED).isEmpty();
  }

  @Test
  void tokenIssuedAfterTheCachedVersion_isAcceptedAtOnce() throws Exception {
    final UUID user = UUID.randomUUID();
    TOKEN_VERSIONS.put(user.toString(), 0);
    assertThat(send("GET", "/api/users/profile", versioned(user, 0), Map.of(), null).statusCode()).isEqualTo(200);
    TOKEN_VERSIONS.put(user.toString(), 1);

    // vừa đổi mật khẩu: token mới mang version mới, không được bị bản nhớ tạm từ chối
    assertThat(send("GET", "/api/users/profile", versioned(user, 1), Map.of(), null).statusCode()).isEqualTo(200);
  }

  @Test
  void userServiceFailing_stillLetsAValidTokenThrough() throws Exception {
    final UUID user = UUID.randomUUID();
    TOKEN_VERSIONS.put(user.toString(), -1);

    assertThat(send("GET", "/api/users/profile", versioned(user, 0), Map.of(), null).statusCode()).isEqualTo(200);
  }

  private static String versioned(final UUID userId, final int version) {
    final long now = System.currentTimeMillis();
    return Jwts.builder()
        .issuedAt(new Date(now - 1_000))
        .expiration(new Date(now + 60_000))
        .claim("email", "e2e@test.com")
        .claim("authorities", ROLE_USER)
        .claim("userId", userId.toString())
        .claim("tv", version)
        .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
        .compact();
  }

  @Test
  void upstream503_isNotSentAgain() throws Exception {
    final HttpResponse<String> response = send("POST", "/api/admin/airports/import",
        token(UUID.randomUUID(), ROLE_ADMIN, SECRET, 60_000), Map.of("X-Stub-Status", "503"), null);

    assertThat(response.statusCode()).isEqualTo(503);
    assertThat(RECEIVED).hasSize(1);
  }

  private HttpResponse<String> send(final String method, final String path, final String token,
      final Map<String, String> headers, final String body) throws Exception {
    final HttpRequest.Builder builder = HttpRequest.newBuilder(
        URI.create("http://localhost:" + this.port + path));
    if (token != null) {
      builder.header("Authorization", "Bearer " + token);
    }
    headers.forEach(builder::header);
    if (body != null) {
      builder.header("Content-Type", "application/json");
    }
    builder.method(method, body == null ? BodyPublishers.noBody() : BodyPublishers.ofString(body));
    return this.client.send(builder.build(), BodyHandlers.ofString());
  }

  private static String token(final UUID userId, final String authorities, final String secret,
      final long ttlMillis) {
    return token(userId, authorities, secret, ttlMillis, null);
  }

  private static String token(final UUID userId, final String authorities, final String secret,
      final long ttlMillis, final UUID airlineId) {
    final long now = System.currentTimeMillis();
    return Jwts.builder()
        .claim("airlineId", airlineId == null ? null : airlineId.toString())
        .issuedAt(new Date(now - 120_000))
        .expiration(new Date(now + ttlMillis))
        .claim("email", "e2e@test.com")
        .claim("authorities", authorities)
        .claim("userId", userId.toString())
        .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
        .compact();
  }

  private static HttpServer startDownstream() {
    try {
      final HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
      server.createContext("/", GatewayJwtE2ETest::record);
      server.start();
      return server;
    } catch (final IOException ex) {
      throw new IllegalStateException("Cannot start downstream stub", ex);
    }
  }

  private static void record(final HttpExchange exchange) throws IOException {
    final Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    exchange.getRequestHeaders().forEach((name, values) -> headers.put(name, new ArrayList<>(values)));
    final String received = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    final String requested = exchange.getRequestURI().getPath();
    if (requested.startsWith("/internal/users/")) {
      final Integer version = TOKEN_VERSIONS.get(requested.split("/")[3]);
      final byte[] reply = ("{\"success\":true" + (version == null ? "" : ",\"data\":" + version) + "}")
          .getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(version != null && version < 0 ? 500 : 200, reply.length);
      exchange.getResponseBody().write(reply);
      exchange.close();
      return;
    }
    RECEIVED.add(new StubRequest(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), headers, received));

    int status = 200;
    String json = "{\"success\":true}";
    final String path = exchange.getRequestURI().getPath();
    if ("GET".equals(exchange.getRequestMethod()) && path.startsWith("/api/airlines/")) {
      final String id = path.substring("/api/airlines/".length());
      if ("admin".equals(id)) {
        final List<String> caller = exchange.getRequestHeaders().get("X-User-Id");
        if (caller != null && caller.contains(ACTING_OWNER.toString())) {
          json = "{\"success\":true,\"data\":{\"id\":\"" + ACTING_AIRLINE + "\",\"ownerId\":\"" + ACTING_OWNER + "\"}}";
        }
      } else if (id.equals(ACTING_AIRLINE.toString())) {
        json = "{\"success\":true,\"data\":{\"id\":\"" + id + "\",\"ownerId\":\"" + ACTING_OWNER + "\"}}";
      } else if (id.equals(MISSING_AIRLINE.toString())) {
        status = 404;
      } else if (id.equals(BROKEN_AIRLINE.toString())) {
        status = 500;
      }
    }
    if (headers.containsKey("X-Stub-Status")) {
      status = Integer.parseInt(headers.get("X-Stub-Status").get(0));
    }
    final byte[] body = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, body.length);
    exchange.getResponseBody().write(body);
    exchange.close();
  }

  private record StubRequest(String method, String path, Map<String, List<String>> headerMap, String body) {

    List<String> headers(final String name) {
      return this.headerMap.getOrDefault(name, List.of());
    }
  }
}
