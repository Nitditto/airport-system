package com.nitditto.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

  // Inject Clock (thay vì LocalDate.now()) để kiểm thử cửa sổ sinh suất bay mà không phụ thuộc ngày thật.
  @Bean
  public Clock clock() {
    return Clock.systemUTC();
  }
}
