package com.nitditto.service;

import com.nitditto.payload.response.NotificationResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface NotificationQueryService {

  Page<NotificationResponse> search(NotificationFilter filter, Pageable pageable);
}
