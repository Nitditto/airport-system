package com.nitditto;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nitditto.exception.TooManyLoginAttemptsException;
import com.nitditto.service.LoginAttemptLimiter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginAttemptLimiterTest {

  private Instant now = Instant.parse("2027-01-01T00:00:00Z");
  private final Clock clock = new Clock() {
    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(final java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return LoginAttemptLimiterTest.this.now;
    }
  };
  private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(this.clock, 3, 5);

  private void attempts(final String email, final String ip, final int times) {
    for (int i = 0; i < times; i++) {
      this.limiter.acquire(email, ip);
    }
  }

  @Test
  void blocksAfterTheLimitUntilTheWindowPasses() {
    this.attempts("a@test.com", "1.1.1.1", 3);

    assertThatThrownBy(() -> this.limiter.acquire("A@Test.com", "1.1.1.1"))
        .isInstanceOf(TooManyLoginAttemptsException.class);

    this.now = this.now.plus(Duration.ofMinutes(5));
    assertThatCode(() -> this.limiter.acquire("a@test.com", "1.1.1.1")).doesNotThrowAnyException();
  }

  @Test
  void anotherAddressAndASuccessfulLoginAreNotBlocked() {
    this.attempts("a@test.com", "1.1.1.1", 3);
    assertThatCode(() -> this.limiter.acquire("a@test.com", "2.2.2.2")).doesNotThrowAnyException();

    this.limiter.reset("a@test.com", "1.1.1.1");
    assertThatCode(() -> this.attempts("a@test.com", "1.1.1.1", 3)).doesNotThrowAnyException();
  }
}
