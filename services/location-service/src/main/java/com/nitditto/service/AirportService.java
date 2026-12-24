package com.nitditto.service;

import com.nitditto.payload.request.AirportRequest;
import com.nitditto.payload.response.AirportResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface AirportService {

  AirportResponse createAirport(AirportRequest airportRequest, UUID actorId);

  AirportResponse getAirportById(UUID id);

  /** Tra nhiều sân bay trong một lần cho service khác; id không tồn tại bị bỏ qua (không có key trong map). */
  Map<UUID, AirportResponse> getAirportsByIds(List<UUID> ids);

  /** Chỉ sân bay đang dùng (danh sách công khai cho tìm chuyến và form của chủ hãng). */
  List<AirportResponse> getAllAirports();

  /** Admin: mọi sân bay kể cả đã ngừng dùng; {@code q} khớp mã IATA hoặc tên. */
  Page<AirportResponse> searchForAdmin(String q, Boolean active, Pageable pageable);

  AirportResponse updateAirport(UUID id, AirportRequest airportRequest, UUID actorId);

  /** Ngừng dùng (active=false), không xoá cứng: chuyến đã có vẫn tra được sân bay. Idempotent. */
  void deleteAirportById(UUID id, UUID actorId);

  List<AirportResponse> getAirportsByCityId(UUID cityId);
}
