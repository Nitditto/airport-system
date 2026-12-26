package com.nitditto.repository;

import com.nitditto.enums.UserRole;
import com.nitditto.enums.UserStatus;
import com.nitditto.model.User;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

@Repository
public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {

  User findByEmail(String email);

  boolean existsByEmail(String email);

  Page<User> findByAirlineIdAndRole(UUID airlineId, UserRole role, Pageable pageable);

  Optional<User> findByIdAndAirlineIdAndRole(UUID id, UUID airlineId, UserRole role);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  List<User> findByRoleAndStatus(UserRole role, UserStatus status);
}
