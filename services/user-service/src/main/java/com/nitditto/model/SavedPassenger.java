package com.nitditto.model;

import com.nitditto.entity.BaseEntity;
import com.nitditto.enums.Gender;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "saved_passengers", indexes = {
    @Index(name = "idx_saved_passenger_user_created", columnList = "user_id, created_at")
})
public class SavedPassenger extends BaseEntity {

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(nullable = false, length = 100)
  private String firstName;

  @Column(nullable = false, length = 100)
  private String lastName;

  @Column(nullable = false)
  private LocalDate dateOfBirth;

  // varchar thay vì ENUM của MySQL: ddl-auto: update không thêm được giá trị mới vào cột ENUM.
  @Enumerated(EnumType.STRING)
  @Column(nullable = false, columnDefinition = "varchar(16)")
  private Gender gender;

  @Column(length = 60)
  private String nationality;

  private String email;

  @Column(length = 10)
  private String phone;
}
