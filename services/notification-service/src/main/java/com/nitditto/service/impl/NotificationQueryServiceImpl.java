package com.nitditto.service.impl;

import com.nitditto.payload.response.NotificationResponse;
import com.nitditto.repository.NotificationRepository;
import com.nitditto.repository.spec.NotificationSpecs;
import com.nitditto.service.NotificationFilter;
import com.nitditto.service.NotificationQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationQueryServiceImpl implements NotificationQueryService {

  private final NotificationRepository notificationRepository;

  @Override
  public Page<NotificationResponse> search(final NotificationFilter filter, final Pageable pageable) {
    return this.notificationRepository.findAll(NotificationSpecs.forAdmin(filter), pageable)
        .map(NotificationResponse::of);
  }
}
