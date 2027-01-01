package com.nitditto.service;

import com.nitditto.exception.TooManyLoginAttemptsException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Chặn dò mật khẩu theo cặp email + địa chỉ khách.
 * shortcut: đếm trong bộ nhớ của một instance, chuyển sang Redis khi chạy nhiều user-service.
 */
@Component
public class LoginAttemptLimiter {

  private static final int PURGE_THRESHOLD = 10_000;

  private record Window(Instant start, int attempts) {
  }

  private final Map<String, Window> windows = new ConcurrentHashMap<>();
  private final Clock clock;
  private final int maxAttempts;
  private final Duration window;

  public LoginAttemptLimiter(final Clock clock,
      @Value("${auth.login.max-attempts:5}") final int maxAttempts,
      @Value("${auth.login.window-minutes:5}") final long windowMinutes) {
    this.clock = clock;
    this.maxAttempts = maxAttempts;
    this.window = Duration.ofMinutes(windowMinutes);
  }

  /** Tính một lần thử trước khi kiểm mật khẩu (để gửi song song cũng không vượt được); quá hạn mức thì ném lỗi. */
  public void acquire(final String email, final String clientIp) {
    final Instant now = this.clock.instant();
    if (this.windows.size() > PURGE_THRESHOLD) {
      this.windows.values().removeIf(w -> this.expired(w, now));
    }
    final Window updated = this.windows.compute(key(email, clientIp), (k, w) -> w == null || this.expired(w, now)
        ? new Window(now, 1) : new Window(w.start(), w.attempts() + 1));
    if (updated.attempts() > this.maxAttempts) {
      throw new TooManyLoginAttemptsException();
    }
  }

  public void reset(final String email, final String clientIp) {
    this.windows.remove(key(email, clientIp));
  }

  private boolean expired(final Window w, final Instant now) {
    return !now.isBefore(w.start().plus(this.window));
  }

  private static String key(final String email, final String clientIp) {
    return email.toLowerCase(Locale.ROOT) + '|' + clientIp;
  }
}
