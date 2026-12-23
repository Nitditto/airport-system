package com.nitditto.service;

import com.nitditto.model.Flight;
import com.nitditto.model.FlightSchedule;
import com.nitditto.payload.response.FlightScheduleGenerationResponse;
import java.util.UUID;

public interface FlightScheduleGenerationService {

  /**
   * Sinh các suất bay còn thiếu của lịch, từ hôm nay đến hết cửa sổ horizon (không vượt endDate). Chạy lại không tạo
   * suất trùng. Không kiểm tra quyền: chỉ gọi từ luồng đã xác định hãng (owner đã qua guard, hoặc job nền).
   */
  FlightScheduleGenerationResponse generateAhead(FlightSchedule schedule, Flight flight);

  /** Như trên nhưng sinh tối đa {@code maxInstances} suất (job đêm dùng để chia đều ngân sách theo hãng). */
  FlightScheduleGenerationResponse generateAhead(FlightSchedule schedule, Flight flight, int maxInstances);

  /**
   * Dời các suất sắp tới chưa bán ghế của lịch sang giờ đi/đến hiện tại của lịch (gọi sau khi owner đổi giờ).
   * Suất đã có khách giữ nguyên giờ cũ. Trả về số suất đã dời.
   */
  int rescheduleUpcoming(FlightSchedule schedule);

  /** Owner bấm "Sinh ngay" cho lịch của hãng mình. */
  FlightScheduleGenerationResponse generateNow(UUID userId, UUID scheduleId);
}
