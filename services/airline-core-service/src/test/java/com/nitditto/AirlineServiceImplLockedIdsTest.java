package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nitditto.enums.AirlineStatus;
import com.nitditto.repository.AircraftRepository;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.impl.AirlineServiceImpl;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class AirlineServiceImplLockedIdsTest {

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
  void lockedAirlines_areTheSuspendedAndBannedOnes() {
    final UUID locked = UUID.randomUUID();
    when(this.airlineRepository.findIdsByStatusIn(any())).thenReturn(List.of(locked));

    assertThat(this.service.getLockedAirlineIds()).containsExactly(locked);

    @SuppressWarnings("unchecked")
    final ArgumentCaptor<Collection<AirlineStatus>> statuses = ArgumentCaptor.forClass(Collection.class);
    verify(this.airlineRepository).findIdsByStatusIn(statuses.capture());
    assertThat(statuses.getValue()).containsExactlyInAnyOrder(AirlineStatus.SUSPENDED, AirlineStatus.BANNED);
  }
}
