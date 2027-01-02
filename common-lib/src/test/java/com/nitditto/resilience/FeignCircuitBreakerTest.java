package com.nitditto.resilience;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import feign.Client;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import feign.Target;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class FeignCircuitBreakerTest {

  private final AtomicInteger calls = new AtomicInteger();
  private int status = 200;
  private boolean down;

  private final Client delegate = (request, options) -> {
    this.calls.incrementAndGet();
    if (this.down) {
      throw new IOException("connect timed out");
    }
    return Response.builder().status(this.status).request(request).headers(Map.of()).build();
  };
  private final Client client = new FeignCircuitBreaker().enrich(this.delegate);

  private static Request request(final String service) {
    final RequestTemplate template = new RequestTemplate();
    template.feignTarget(new Target.HardCodedTarget<>(Object.class, service, "http://" + service));
    return Request.create(Request.HttpMethod.GET, "http://host/path", Map.of(), null, StandardCharsets.UTF_8, template);
  }

  private void send(final String service, final int times) {
    for (int i = 0; i < times; i++) {
      try {
        this.client.execute(request(service), new Request.Options());
      } catch (final IOException ignored) {
        // lỗi mong đợi của service đích
      }
    }
  }

  @Test
  void opensAfterRepeatedFailuresAndStopsCalling() {
    this.down = true;
    this.send("pricing-service", 10);

    final IOException refused = assertThrows(IOException.class,
        () -> this.client.execute(request("pricing-service"), new Request.Options()));

    assertTrue(refused.getMessage().contains("pricing-service"));
    assertEquals(10, this.calls.get());
  }

  @Test
  void serverErrorsCountButTheResponseStillReachesTheCaller() throws IOException {
    this.status = 500;
    assertEquals(500, this.client.execute(request("seat-service"), new Request.Options()).status());
    this.send("seat-service", 20);

    assertEquals(10, this.calls.get());
  }

  @Test
  void clientErrorsDoNotOpen() {
    this.status = 404;
    this.send("seat-service", 30);

    assertEquals(30, this.calls.get());
  }

  @Test
  void eachServiceHasItsOwnBreaker() {
    this.down = true;
    this.send("pricing-service", 20);
    this.down = false;
    this.send("seat-service", 1);

    assertEquals(11, this.calls.get());
  }
}
