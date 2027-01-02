package com.nitditto.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.nitditto.config.AccessPolicy.Access;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;

/**
 * Bảng quyền của gateway dạng bảng: thêm luật ở AccessPolicy thì thêm dòng ở đây (một ca khớp, một ca biến thể path).
 * DENY = không luật nào khớp, gateway trả 403 sau khi xác thực.
 */
class AccessPolicyTest {

  private static final String ID = "0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b";

  @ParameterizedTest(name = "{0} {1} -> {2}")
  @CsvSource({
      // công khai
      "GET,    /api/airports,                                PUBLIC",
      "GET,    /api/airports/city/" + ID + ",                PUBLIC",
      "GET,    /api/flights/search,                          PUBLIC",
      "GET,    /api/flights/fare-calendar,                   PUBLIC",
      "POST,   /api/fares/search,                            PUBLIC",
      "GET,    /api/payments/vnpay-ipn,                      PUBLIC",
      "POST,   /api/bookings/lookup,                         PUBLIC",
      "POST,   /api/bookings/lookup/view,                    PUBLIC",
      // chỉ đúng hai thao tác tra cứu là công khai
      "GET,    /api/bookings/lookup,                         AUTHENTICATED",
      "POST,   /api/bookings/lookup/other,                   AUTHENTICATED",
      "POST,   /api/payments/vnpay-ipn,                      AUTHENTICATED",
      "POST,   /api/airports,                                ADMIN",
      // hoàn tiền: chỉ ADMIN
      "GET,    /api/admin/wallets,                           ADMIN",
      "POST,   /api/admin/wallets/" + ID + "/adjust,         ADMIN",
      "GET,    /api/admin/refunds,                           ADMIN",
      "PATCH,  /api/admin/refunds/" + ID + "/mark-succeeded, ADMIN",
      "GET,    /api/admin/payments,                          ADMIN",
      "GET,    /api/admin/bookings,                          ADMIN",
      "GET,    /api/admin/bookings/stats,                    ADMIN",
      "GET,    /api/admin/bookings/report,                   ADMIN",
      "GET,    /api/admin/bookings/" + ID + "/timeline,      ADMIN",
      "GET,    /api/admin/ops/outbox,                        ADMIN",
      "GET,    /api/admin/notifications,                     ADMIN",
      "GET,    /api/admin/notifications/dlt,                 ADMIN",
      "POST,   /api/admin/notifications/dlt/booking.reservation.confirmed/replay, ADMIN",
      "GET,    /api/admin/bookings/dlt,                      ADMIN",
      "POST,   /api/admin/bookings/dlt/payment.transaction.succeeded/replay, ADMIN",
      "GET,    /api/admin/flight-instances/dlt,              ADMIN",
      "POST,   /api/admin/flight-instances/dlt/seat.inventory.changed/replay, ADMIN",
      "GET,    /api/admin/seats/dlt,                         ADMIN",
      "POST,   /api/admin/seats/dlt/flight.instance.created/replay, ADMIN",
      "POST,   /api/admin/ops/outbox/" + ID + "/retry,     ADMIN",
      "GET,    /api/admin/payments/stats,                    ADMIN",
      "POST,   /api/admin/bookings/" + ID + "/cancel,     ADMIN",
      "POST,   /api/admin/bookings/" + ID + "/resend-ticket, ADMIN",
      "GET,    /api/admin/flight-instances,                  ADMIN",
      "GET,    /api/admin/flight-instances/load-factor,      ADMIN",
      "POST,   /api/admin/flight-instances/" + ID + "/cancel, ADMIN",
      "GET,    /api/admin/airports,                          ADMIN",
      "POST,   /api/admin/airports/import,                   ADMIN",
      "POST,   /api/admin/cities/import,                     ADMIN",
      "POST,   /api/admin/payments/" + ID + "/refund-duplicate, ADMIN",
      "POST,   /api/admin/Refunds/" + ID + "/retry/,         ADMIN",
      // lệnh nội bộ đã chuyển sang /internal/**: gateway không có luật nào cho chúng
      "POST,   /internal/seat-instances/free,                DENY",
      "POST,   /internal/payments/initiate,                  DENY",
      "PATCH,  /internal/bookings/" + ID + "/confirm-payment, DENY",
      // quản trị
      // upload ảnh là một phần của việc sửa: admin đóng vai chủ hãng cũng làm được
      "POST,   /api/airlines/logo-upload,                    OWNER_OR_ACTING_ADMIN",
      "POST,   /api/meals/image-upload,                      OWNER_OR_ACTING_ADMIN",
      "POST,   /api/meals,                                   OWNER",
      "GET,    /api/airlines,                                ADMIN",
      "GET,    /api/airlines/admin,                          MEMBER_OR_ADMIN",
      "GET,    /api/users/airline-staff,                     OWNER_WITH_AIRLINE",
      "POST,   /api/users/airline-staff,                     OWNER_WITH_AIRLINE",
      "PATCH,  /api/users/airline-staff/" + ID + "/status,   OWNER_WITH_AIRLINE",
      "POST,   /api/admin/airlines,                         ADMIN",
      "POST,   /api/admin/airlines/batch-by-owner-ids,      ADMIN",
      "POST,   /api/admin/airlines/" + ID + "/approve,       ADMIN",
      "POST,   /api/admin/airlines/" + ID + "/reactivate,     ADMIN",
      "POST,   /api/airlines/" + ID + "/approve,             OWNER",
      "POST,   /api/admin/airlines/" + ID + "/BAN;x=1,       ADMIN",
      "PATCH,  /api/users/" + ID + "/Status/,               ADMIN",
      "PATCH,  /api/users/" + ID + "/role,                  ADMIN",
      "GET,    /api/admin/audit,                            ADMIN",
      "GET,    /api/admin/anything/else,                    ADMIN",
      "GET,    /api/users,                                  ADMIN",
      "POST,   /api/users,                                  ADMIN",
      "POST,   /api/users/" + ID + "/password-reset,         ADMIN",
      "POST,   /api/users/me/password,                      AUTHENTICATED",
      "PUT,    /api/users/me,                               AUTHENTICATED",
      "GET,    /api/users/me/passengers,                    AUTHENTICATED",
      "POST,   /api/users/me/passengers,                    AUTHENTICATED",
      "DELETE, /api/users/me/passengers/" + ID + ",        AUTHENTICATED",
      "POST,   /api/users/batch-by-ids,                     ADMIN",
      "GET,    /api/users/" + ID + ",                        AUTHENTICATED",
      "PUT,    /api/flight-instance-cabins/" + ID + ",       ADMIN",
      "GET,    /api/flight-instance-cabins/" + ID + ",       AUTHENTICATED",
      "PUT,    /api/cities/" + ID + ",                       ADMIN",
      "GET,    /api/cities,                                  AUTHENTICATED",
      // ghi của khách
      "POST,   /api/seat-instances/hold,                     AUTHENTICATED",
      "POST,   /api/seat-instances/release/,                 AUTHENTICATED",
      "POST,   /api/fares/batch-by-ids,                      AUTHENTICATED",
      "POST,   /api/airports/Batch-By-Ids/,                  AUTHENTICATED",
      // batch-by-ids ngoài allowlist rơi về luật nhóm của resource đó, không thành đọc tự do
      "POST,   /api/meals/batch-by-ids,                      OWNER",
      "POST,   /api/cities/batch-by-ids,                     ADMIN",
      "POST,   /api/unknown/batch-by-ids,                    DENY",
      "POST,   /api/bookings,                                AUTHENTICATED",
      "POST,   /api/bookings/trip,                           AUTHENTICATED",
      "GET,    /api/bookings/airline/flight-instances/" + ID + "/manifest, AUTHENTICATED",
      "GET,    /api/bookings/airline/report,                 OWNER",
      "POST,   /api/bookings/airline/tickets/" + ID + "/check-in, OWNER_OR_STAFF",
      "POST,   /api/bookings/airline/tickets/" + ID + "/board, OWNER_OR_STAFF",
      "POST,   /api/bookings/" + ID + "/check-in,             AUTHENTICATED",
      "POST,   /api/bookings/" + ID + "/seats/change,         AUTHENTICATED",
      "GET,    /api/flight-instances/load-factor,            OWNER",
      "GET,    /api/users/profile,                           AUTHENTICATED",
      // dữ liệu của hãng
      "GET,    /api/flights/" + ID + ",                      AUTHENTICATED",
      "PUT,    /api/flights/" + ID + ",                      OWNER_OR_ACTING_ADMIN",
      // POST không phải sửa/xoá hãng nên admin không đóng vai chủ hãng được.
      "POST,   /api/flight-schedules/" + ID + "/generate,    OWNER",
      "POST,   /api/seat-maps/" + ID + "/apply-pricing,      OWNER",
      "POST,   /api/fares/copy,                              OWNER",
      "POST,   /api/flight-extras/copy,                      OWNER",
      "POST,   /api/flights/batch-by-ids,                    OWNER",
      "POST,   /api/flight-extras/flight/" + ID + "/apply-defaults, OWNER",
      "GET,    /api/aircraft-seat-templates,                 AUTHENTICATED",
      "POST,   /api/aircraft-seat-templates/apply,           OWNER",
      "POST,   /api/meals,                                   OWNER",
      "PATCH,  /api/fares/" + ID + ",                       OWNER_OR_ACTING_ADMIN",
      "DELETE, /api/aircrafts/" + ID + ",                    OWNER_OR_ACTING_ADMIN",
      "POST,   /api/seat-instances/price/price,              OWNER",
      "POST,   /api/fares/batch-by-ids/extra,                OWNER",
      // không luật nào khớp
      "GET,    /api/unknown,                                 DENY",
      "PUT,    /api/users-extra,                             DENY"
  })
  void resolvesAccess(final String method, final String path, final String expected) {
    final var actual = AccessPolicy.resolve(HttpMethod.valueOf(method), path);

    if ("DENY".equals(expected)) {
      assertThat(actual).isEmpty();
    } else {
      assertThat(actual).contains(Access.valueOf(expected));
    }
  }

  @ParameterizedTest
  @CsvSource({"/api/payments/vnpay-ipn/../initiate", "/api//flights", "/api/flights/%2e%2e", "/api/./flights",
      "/api/flights/."})
  void nonCanonicalPaths_neverMatchAnyRule(final String path) {
    assertThat(AccessPolicy.resolve(HttpMethod.GET, path)).isEmpty();
  }

  @Test
  void publicRules_matchTheRawPathOnly_soMatrixOrCaseVariantsAreNotPublic() {
    assertThat(AccessPolicy.resolve(HttpMethod.GET, "/api/airports;x=1")).contains(Access.AUTHENTICATED);
    assertThat(AccessPolicy.resolve(HttpMethod.GET, "/API/airports")).contains(Access.AUTHENTICATED);
  }

  @ParameterizedTest
  @CsvSource({"/api/flights/airline, true", "/api/airlines/admin, true", "/api/bookings/airline/flight-instances/x/manifest, true",
      "/api/bookings/airline, true", "/api/bookings, false", "/api/bookings/x, false", "/api/users/me, false",
      "/api/payments, false"})
  void airlineScopedPaths_areOnlyAirlineData(final String path, final boolean expected) {
    assertThat(AccessPolicy.isAirlineScoped(path)).isEqualTo(expected);
  }
}
