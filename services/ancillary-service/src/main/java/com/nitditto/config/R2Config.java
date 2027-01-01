package com.nitditto.config;

import com.nitditto.storage.R2ImageSigner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class R2Config {

  @Bean
  public R2ImageSigner r2ImageSigner(@Value("${r2.account-id:}") final String accountId,
      @Value("${r2.access-key-id:}") final String accessKeyId,
      @Value("${r2.secret-access-key:}") final String secretAccessKey, @Value("${r2.bucket:}") final String bucket,
      @Value("${r2.public-base-url:}") final String publicBaseUrl) {
    return new R2ImageSigner(accountId, accessKeyId, secretAccessKey, bucket, publicBaseUrl);
  }
}
