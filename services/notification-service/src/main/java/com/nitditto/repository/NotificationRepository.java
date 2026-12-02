package com.nitditto.repository;

import com.nitditto.model.Notification;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

  Optional<Notification> findByEventId(UUID eventId);
}
