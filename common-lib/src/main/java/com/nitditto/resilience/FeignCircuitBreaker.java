package com.nitditto.resilience;

import feign.Capability;
import feign.Client;
import feign.Response;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;

/**
 * Circuit breaker cho mọi Feign client, mỗi service đích một cái. Bọc ở tầng HTTP client nên lỗi vẫn là FeignException
 * như cũ (mạch mở = IOException → RetryableException), header vẫn chuyển tiếp, 4xx không tính là lỗi.
 */
@Component
@ConditionalOnClass(name = {"feign.Capability", "io.github.resilience4j.circuitbreaker.CircuitBreaker"})
public class FeignCircuitBreaker implements Capability {

  private final CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
      .slidingWindowSize(20)
      .minimumNumberOfCalls(10)
      .failureRateThreshold(50)
      .waitDurationInOpenState(Duration.ofSeconds(30))
      .permittedNumberOfCallsInHalfOpenState(3)
      .build());

  @Override
  public Client enrich(final Client client) {
    return (request, options) -> {
      final String service = request.requestTemplate().feignTarget().name();
      final CircuitBreaker breaker = this.registry.circuitBreaker(service);
      if (!breaker.tryAcquirePermission()) {
        throw new IOException("Circuit breaker is open for " + service);
      }
      final long start = System.nanoTime();
      try {
        final Response response = client.execute(request, options);
        if (response.status() >= 500) {
          breaker.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS,
              new IOException("HTTP " + response.status()));
        } else {
          breaker.onSuccess(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        }
        return response;
      } catch (final IOException | RuntimeException ex) {
        breaker.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS, ex);
        throw ex;
      }
    };
  }
}
