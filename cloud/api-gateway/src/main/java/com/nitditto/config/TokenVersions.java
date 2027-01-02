package com.nitditto.config;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Khoá tài khoản, đổi role hoặc đổi mật khẩu làm tăng tokenVersion ở user-service: token mang version cũ bị từ chối
 * ngay, không chờ hết hạn.
 */
@Component
class TokenVersions {

  private static final Logger log = LoggerFactory.getLogger(TokenVersions.class);
  private static final int UNKNOWN = -1;
  private static final int NO_SUCH_USER = Integer.MAX_VALUE;
  private static final int MAX_ENTRIES = 10_000;

  private record Entry(int version, long fetchedAt) {
  }

  private final Map<UUID, Entry> cache = new ConcurrentHashMap<>();
  private final RestTemplate restTemplate;
  private final long ttlMillis;

  TokenVersions(@Qualifier("tokenVersionRestTemplate") final RestTemplate restTemplate,
      @Value("${gateway.token-version.cache-ttl-ms:5000}") final long ttlMillis) {
    this.restTemplate = restTemplate;
    this.ttlMillis = ttlMillis;
  }

  boolean isCurrent(final UUID userId, final int tokenVersion) {
    final long now = System.currentTimeMillis();
    Entry entry = this.cache.get(userId);
    // token mới hơn bản nhớ tạm (vừa đổi mật khẩu) thì hỏi lại ngay
    if (entry == null || now - entry.fetchedAt() > this.ttlMillis
        || (entry.version() != UNKNOWN && tokenVersion > entry.version())) {
      entry = new Entry(this.fetch(userId), now);
      // shortcut: xoá sạch khi đầy thay vì LRU; đổi khi có hơn 10k người dùng hoạt động cùng lúc
      if (this.cache.size() >= MAX_ENTRIES) {
        this.cache.clear();
      }
      this.cache.put(userId, entry);
    }
    return entry.version() == UNKNOWN || entry.version() == tokenVersion;
  }

  private int fetch(final UUID userId) {
    try {
      final JsonNode body = this.restTemplate.getForObject(
          "http://user-service/internal/users/{id}/token-version", JsonNode.class, userId);
      return body == null ? UNKNOWN : body.path("data").asInt(UNKNOWN);
    } catch (final HttpClientErrorException.NotFound ex) {
      return NO_SUCH_USER;
    } catch (final RestClientException | IllegalStateException ex) {
      // user-service hỏng không được kéo cả hệ thống: tạm tin chữ ký và hạn của token như trước
      log.warn("Could not check the token version of user {}: {}", userId, ex.getMessage());
      return UNKNOWN;
    }
  }

  @Configuration
  static class TokenVersionClientConfig {

    // Timeout ngắn: lời gọi này nằm trên đường đi của mọi request đã đăng nhập.
    @Bean
    @LoadBalanced
    RestTemplate tokenVersionRestTemplate() {
      final SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
      factory.setConnectTimeout(1_000);
      factory.setReadTimeout(1_000);
      return new RestTemplate(factory);
    }
  }
}
