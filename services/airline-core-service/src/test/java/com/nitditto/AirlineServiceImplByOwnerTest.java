package com.nitditto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.nitditto.model.Airline;
import com.nitditto.repository.AircraftRepository;
import com.nitditto.repository.AirlineRepository;
import com.nitditto.service.impl.AirlineServiceImpl;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class AirlineServiceImplByOwnerTest {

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
  void mapsAirlinesByOwner_andKeepsOneWhenAnOwnerHasTwo() {
    final UUID owner = UUID.randomUUID();
    final UUID otherOwner = UUID.randomUUID();
    final UUID noAirline = UUID.randomUUID();
    final List<UUID> ownerIds = List.of(owner, otherOwner, noAirline);
    when(this.airlineRepository.findByOwnerIdIn(ownerIds)).thenReturn(List.of(
        Airline.builder().ownerId(owner).name("First").build(),
        Airline.builder().ownerId(owner).name("Second").build(),
        Airline.builder().ownerId(otherOwner).name("Other").build()));

    final var byOwner = this.service.getAirlinesByOwnerIds(ownerIds);

    assertThat(byOwner).containsOnlyKeys(owner, otherOwner);
    assertThat(byOwner.get(owner).getName()).isEqualTo("First");
    assertThat(byOwner.get(otherOwner).getName()).isEqualTo("Other");
  }
}
