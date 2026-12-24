package com.nitditto.payload.response;

/** {@code waiting}: số message trong DLT chưa được xử lý lại (từ offset đã commit của nhóm replay tới cuối). */
public record DeadLetterTopicResponse(String topic, String deadLetterTopic, long waiting) {
}
