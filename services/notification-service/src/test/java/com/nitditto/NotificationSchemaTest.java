package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;

import com.nitditto.testsupport.SchemaParity;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://localhost:3306/airline_notification_flyway?createDatabaseIfNotExist=true",
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=none",
    "spring.jpa.properties.jakarta.persistence.schema-generation.scripts.action=create",
    "spring.jpa.properties.jakarta.persistence.schema-generation.scripts.create-target=target/hibernate-schema.sql",
    "spring.jpa.properties.hibernate.hbm2ddl.delimiter=;",
    "spring.jpa.properties.hibernate.format_sql=true"
})
class NotificationSchemaTest {

  static {
    SchemaParity.reset("airline_notification_flyway", "target/hibernate-schema.sql");
  }

  @Test
  void migrationsBuildTheSchemaTheEntitiesExpect() throws Exception {
    assertThat(SchemaParity.describe("airline_notification_flyway"))
        .containsExactlyElementsOf(SchemaParity.expected("airline_notification_reference", "target/hibernate-schema.sql"));
  }
}
