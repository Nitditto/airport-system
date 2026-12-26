package com.nitditto.config;

import tools.jackson.databind.JsonNode;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Admin sửa/xoá hộ dữ liệu của một hãng: admin khai {@code X-Acting-Airline-Id}, gateway tra chủ hãng đó ở airline-core
 * và chuyển tiếp request như do chính chủ hãng gửi (X-User-Id = chủ hãng). Nhờ vậy mọi kiểm tra sở hữu, trạng thái hãng
 * (canWrite) và kiểm tra chéo cabin/aircraft/flight ở các service vẫn chạy nguyên, admin không bỏ qua được bước nào.
 * Mỗi lần đóng vai ghi một dòng nhật ký (logger {@code audit.admin-act}); danh tính admin đi tiếp ở X-Acting-Admin-Id.
 * Lỗi tra cứu thì từ chối (fail closed).
 */
@Component
class ActingAdmin {

    static final String AIRLINE_HEADER = "X-Acting-Airline-Id";
    static final String ADMIN_HEADER = "X-Acting-Admin-Id";

    private static final Logger AUDIT = LoggerFactory.getLogger("audit.admin-act");

    private final RestTemplate restTemplate;

    ActingAdmin(@Qualifier("actingAdminRestTemplate") final RestTemplate restTemplate) {
        this.restTemplate = restTemplate;
    }

    /** Chủ hãng của hãng đích; ném 400 nếu thiếu/sai header, 404 nếu không có hãng, 503 nếu không tra được. */
    UUID resolveOwner(final UUID adminId, final String airlineHeader, final String method, final String path) {
        final UUID airlineId = this.parse(airlineHeader);
        final JsonNode data = this.fetchAirline(airlineId);
        final String ownerId = data == null ? null : data.path("ownerId").asString(null);
        if (ownerId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "airline not found");
        }
        AUDIT.info("admin={} acts on airline={} owner={} {} {}", adminId, airlineId, ownerId, method, path);
        return UUID.fromString(ownerId);
    }

    /** Chủ hãng của hãng mà nhân viên làm việc; nhân viên chuyển tiếp như chủ hãng này. */
    UUID ownerOfAirline(final UUID airlineId) {
        final JsonNode data = this.fetchAirline(airlineId);
        final String ownerId = data == null ? null : data.path("ownerId").asString(null);
        if (ownerId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "airline not found");
        }
        return UUID.fromString(ownerId);
    }

    /** Hãng của chủ hãng; chưa có hãng thì 403. */
    UUID airlineOfOwner(final UUID ownerId) {
        final JsonNode body;
        try {
            final HttpHeaders headers = new HttpHeaders();
            headers.set("X-User-Id", ownerId.toString());
            body = this.restTemplate.exchange("http://airline-core-service/api/airlines/admin", HttpMethod.GET,
                    new HttpEntity<>(headers), JsonNode.class).getBody();
        } catch (final RestClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "owner has no airline");
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "airline lookup failed");
        } catch (final RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "airline lookup failed");
        }
        final String airlineId = body == null ? null : body.path("data").path("id").asString(null);
        if (airlineId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "owner has no airline");
        }
        return UUID.fromString(airlineId);
    }

    private UUID parse(final String airlineHeader) {
        if (airlineHeader == null || airlineHeader.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, AIRLINE_HEADER + " is required for admin");
        }
        try {
            return UUID.fromString(airlineHeader.trim());
        } catch (final IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, AIRLINE_HEADER + " must be a UUID");
        }
    }

    private JsonNode fetchAirline(final UUID airlineId) {
        try {
            final JsonNode body = this.restTemplate.getForObject("http://airline-core-service/api/airlines/{id}",
                    JsonNode.class, airlineId);
            return body == null ? null : body.path("data");
        } catch (final RestClientResponseException ex) {
            if (ex.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "airline not found");
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "airline lookup failed");
        } catch (final RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "airline lookup failed");
        }
    }

    @Configuration
    static class LookupClientConfig {

        // RestTemplate (không phải RestClient.Builder): bean RestClient.Builder do gateway proxy dùng, không được bị
        // gắn load balancer.
        @Bean
        @LoadBalanced
        RestTemplate actingAdminRestTemplate() {
            final SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(2_000);
            factory.setReadTimeout(5_000);
            return new RestTemplate(factory);
        }
    }
}
