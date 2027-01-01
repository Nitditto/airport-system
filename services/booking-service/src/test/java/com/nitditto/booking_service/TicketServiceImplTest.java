package com.nitditto.booking_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.nitditto.model.Ticket;
import com.nitditto.model.Ticket;
import com.nitditto.payload.request.PassengerRequest;
import com.nitditto.payload.response.PassengerResponse;
import com.nitditto.payload.response.TicketResponse;
import com.nitditto.repository.TicketRepository;
import com.nitditto.service.impl.TicketServiceImpl;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TicketServiceImplTest {

  private final TicketRepository ticketRepository = mock(TicketRepository.class);
  private final TicketServiceImpl service = new TicketServiceImpl(this.ticketRepository);

  @Test
  @SuppressWarnings("unchecked")
  void eachTicketGetsTheSeatOfItsOwnPassenger() {
    when(this.ticketRepository.existsByTicketNumber(anyString())).thenReturn(false);
    when(this.ticketRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> inv.getArgument(0));
    final PassengerResponse an = PassengerResponse.builder().id(UUID.randomUUID()).build();
    final PassengerResponse binh = PassengerResponse.builder().id(UUID.randomUUID()).build();
    final UUID seat14A = UUID.randomUUID();
    final UUID seat14B = UUID.randomUUID();
    final UUID rice = UUID.randomUUID();
    final UUID bag = UUID.randomUUID();

    final List<TicketResponse> tickets = this.service.generateTicketsForBooking(UUID.randomUUID(),
        List.of(an, binh), List.of(PassengerRequest.builder().seatInstanceId(seat14A).mealIds(List.of(rice)).build(),
            PassengerRequest.builder().seatInstanceId(seat14B).ancillaryIds(List.of(bag)).build()));

    assertThat(tickets).extracting(TicketResponse::getPassengerId, TicketResponse::getSeatInstanceId)
        .containsExactly(org.assertj.core.groups.Tuple.tuple(an.getId(), seat14A),
            org.assertj.core.groups.Tuple.tuple(binh.getId(), seat14B));

    final org.mockito.ArgumentCaptor<List<Ticket>> saved = org.mockito.ArgumentCaptor.forClass(List.class);
    org.mockito.Mockito.verify(this.ticketRepository).saveAllAndFlush(saved.capture());
    assertThat(saved.getValue()).extracting(Ticket::getMealIds).containsExactly(List.of(rice), List.of());
    assertThat(saved.getValue()).extracting(Ticket::getAncillaryIds).containsExactly(List.of(), List.of(bag));
  }
}
