package com.nitditto.service;

import com.nitditto.payload.request.FareCalendarRequest;
import com.nitditto.payload.response.DailyFareResponse;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.nitditto.payload.request.FlightSearchRequest;
import com.nitditto.payload.response.FlightInstanceResponse;

public interface FlightSearchService {

  Page<FlightInstanceResponse> searchFlights(FlightSearchRequest request, Pageable pageable);

  /** Giá thấp nhất mỗi ngày có chuyến còn chỗ; ngày không có chuyến không xuất hiện trong danh sách. */
  List<DailyFareResponse> getFareCalendar(FareCalendarRequest request);
}
