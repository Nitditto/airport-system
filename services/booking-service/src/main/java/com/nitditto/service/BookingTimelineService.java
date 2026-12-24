package com.nitditto.service;

import com.nitditto.payload.response.BookingTimelineEntry;
import java.util.List;
import java.util.UUID;

public interface BookingTimelineService {

  List<BookingTimelineEntry> timeline(UUID bookingId);
}
