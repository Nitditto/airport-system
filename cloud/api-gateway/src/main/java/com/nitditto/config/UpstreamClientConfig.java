package com.nitditto.config;

import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class UpstreamClientConfig {

  // Mặc định HttpClient gửi lại sau 1s khi gặp 429/503, kể cả POST: thời gian chờ nhân đôi, thao tác có thể chạy 2 lần.
  @Bean
  ClientHttpRequestFactoryBuilder<?> clientHttpRequestFactoryBuilder() {
    return ClientHttpRequestFactoryBuilder.httpComponents()
        .withHttpClientCustomizer((client) -> client.setRetryStrategy(new DefaultHttpRequestRetryStrategy() {
          @Override
          public boolean retryRequest(final HttpResponse response, final int execCount, final HttpContext context) {
            return false;
          }
        }));
  }
}
