package com.nitditto.service;

import com.nitditto.payload.response.ImportResult;
import java.io.InputStream;
import java.util.UUID;

/**
 * Admin nhập thành phố / sân bay từ CSV. Kiểm mọi dòng trước; có lỗi thì không ghi gì và trả lỗi theo dòng, không lỗi
 * thì ghi tất cả trong một transaction. Chỉ thêm mới: mã đã có trong hệ thống là lỗi, không ghi đè.
 */
public interface MasterDataImportService {

  /** Cột: {@code cityCode,name,countryCode,countryName}. */
  ImportResult importCities(UUID actorId, InputStream csv);

  /** Cột: {@code iataCode,name,cityCode,timeZone}; thành phố phải có sẵn. */
  ImportResult importAirports(UUID actorId, InputStream csv);
}
