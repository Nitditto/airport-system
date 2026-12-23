package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;

import com.nitditto.enums.UserRole;
import com.nitditto.payload.event.AuditEvent;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditEventTest {

  private static AuditEvent of(final Map<String, String> detail) {
    return AuditEvent.of(Instant.parse("2026-12-24T01:00:00Z"), UUID.randomUUID(), UserRole.ROLE_SYSTEM_ADMIN,
        "USER_CREATED", "USER", UUID.randomUUID(), null, detail);
  }

  @Test
  void dropsKeysThatLookLikeSecrets() {
    final Map<String, String> detail = new LinkedHashMap<>();
    detail.put("email", "a@example.com");
    detail.put("temporaryPassword", "k7Qm@x3VbN9Rz5Wd");
    detail.put("Access_Token", "abc");
    detail.put("cardNumber", "4111111111111111");
    detail.put("clientSecret", "s");

    assertThat(of(detail).detail()).containsOnlyKeys("email");
  }

  @Test
  void truncatesLongValuesAndCapsEntryCount() {
    final Map<String, String> detail = new LinkedHashMap<>();
    detail.put("note", "x".repeat(500));
    for (int i = 0; i < 40; i++) {
      detail.put("k" + i, "v");
    }

    final Map<String, String> clean = of(detail).detail();

    assertThat(clean.get("note")).hasSize(200);
    assertThat(clean).hasSize(20);
  }

  @Test
  void nullDetailBecomesEmptyAndNullValuesAreSkipped() {
    assertThat(of(null).detail()).isEmpty();
    final Map<String, String> detail = new LinkedHashMap<>();
    detail.put("a", null);
    assertThat(of(detail).detail()).isEmpty();
  }

  @Test
  void eachEventGetsItsOwnId() {
    assertThat(of(Map.of()).eventId()).isNotEqualTo(of(Map.of()).eventId());
  }
}
