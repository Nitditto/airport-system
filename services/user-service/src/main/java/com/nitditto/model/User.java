package com.nitditto.model;

import com.nitditto.entity.BaseEntity;
import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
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
@Table(name = "users", indexes = {
    @Index(name = "idx_users_role_status", columnList = "role, status"),
    @Index(name = "idx_users_airline_role", columnList = "airline_id, role")})
public class User extends BaseEntity {

  @Column(nullable = false)
  private String fullName;

  @Column(nullable = false, unique = true)
  private String email;

  private String phone;

  @Column(nullable = false)
  private String password;

  @Column(nullable = false)
  private UserRole role;

  // Chỉ nhân viên hãng có; gateway dùng để biết nhân viên làm việc cho hãng nào.
  @Column(name = "airline_id")
  private UUID airlineId;

  private LocalDateTime lastLogin;

  // columnDefinition có default để ddl-auto: update thêm được cột vào bảng users đã có dữ liệu.
  @Enumerated(EnumType.STRING)
  @Column(nullable = false, columnDefinition = "varchar(16) default 'ACTIVE'")
  @Builder.Default
  private UserStatus status = UserStatus.ACTIVE;

  // Tăng khi khoá tài khoản / đổi role: token mang tv cũ nhận ra là đã bị thu hồi (kiểm ở lúc refresh).
  @Column(nullable = false, columnDefinition = "int default 0")
  @Builder.Default
  private int tokenVersion = 0;

  // Tài khoản do admin tạo hoặc cấp lại mật khẩu: người dùng phải tự đặt mật khẩu mới trước khi dùng tiếp.
  @Column(nullable = false, columnDefinition = "boolean default false")
  @Builder.Default
  private boolean mustChangePassword = false;

}
