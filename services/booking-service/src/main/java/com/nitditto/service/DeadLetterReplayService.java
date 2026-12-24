package com.nitditto.service;

import com.nitditto.payload.response.DeadLetterReplayResponse;
import com.nitditto.payload.response.DeadLetterTopicResponse;
import java.util.List;
import java.util.UUID;

public interface DeadLetterReplayService {

  List<DeadLetterTopicResponse> summary();

  /**
   * Gửi lại tối đa {@code max} message từ DLT của {@code topic} vào chính {@code topic}, cũ nhất trước, rồi commit
   * offset để lần sau không gửi lại. Chỉ đọc tới cuối DLT lúc bắt đầu: message lỗi lại sẽ chờ lần sau.
   */
  DeadLetterReplayResponse replay(String topic, int max, UUID actorId);
}
