package com.nitditto.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/** Consumer/deserializer do Spring Boot tạo từ {@code spring.kafka.consumer.*}; ở đây chỉ thêm error handler. */
@Configuration
public class KafkaConsumerConfig {

  @Bean
  public CommonErrorHandler kafkaErrorHandler() {
    // SMTP lỗi tạm thời: thử lại 3 lần cách 2s; hết lượt thì bỏ qua message, bản ghi FAILED còn trong DB để tra.
    return new DefaultErrorHandler(new FixedBackOff(2000L, 3L));
  }
}
