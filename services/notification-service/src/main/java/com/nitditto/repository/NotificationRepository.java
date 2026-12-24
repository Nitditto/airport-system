package com.nitditto.repository;

import com.nitditto.model.Notification;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface NotificationRepository extends JpaRepository<Notification, UUID>,
    JpaSpecificationExecutor<Notification> {

  Optional<Notification> findByEventId(UUID eventId);
}
