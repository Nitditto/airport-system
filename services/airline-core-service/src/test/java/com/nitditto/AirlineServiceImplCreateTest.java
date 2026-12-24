package com.nitditto;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.exception.BusinessException;
import com.nitditto.payload.request.AirlineRequest;
import com.nitditto.repository.AircraftRepository;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.impl.AirlineServiceImpl;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class AirlineServiceImplCreateTest {

  @Mock
  private AirlineRepository airlineRepository;
  @Mock
  private AircraftRepository aircraftRepository;
  @Mock
  private ApplicationEventPublisher events;
  @Mock
  private Clock clock;
  @InjectMocks
  private AirlineServiceImpl service;

  @Test
  void ownerWhoAlreadyHasAnAirline_cannotCreateASecondOne() {
    final UUID ownerId = UUID.randomUUID();
    when(this.airlineRepository.existsByOwnerId(ownerId)).thenReturn(true);

    assertThatThrownBy(() -> this.service.createAirline(new AirlineRequest(), ownerId))
        .isInstanceOf(BusinessException.class)
        .hasMessage("This owner already has an airline");
    verify(this.airlineRepository, never()).save(any());
  }
}
