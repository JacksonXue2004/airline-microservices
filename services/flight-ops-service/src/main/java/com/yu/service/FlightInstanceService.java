package com.yu.service;


import com.yu.payload.request.FlightInstanceRequest;
import com.yu.payload.response.FlightInstanceResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;

public interface FlightInstanceService {
    Page<FlightInstanceResponse> search(String origin, String destination, LocalDate date, Pageable pageable);

    FlightInstanceResponse createFlightInstance(
            Long airlineId,
            FlightInstanceRequest flightInstanceRequest
    ) throws Exception;

    FlightInstanceResponse getFlightInstanceById(Long id) throws Exception;

    Page<FlightInstanceResponse> getByAirlineId(Long airlineId,
                                                Long departureAirportId,
                                                Long arrivalAirportId,
                                                Long flightId,
                                                LocalDate onDate,
                                                Pageable pageable);

    FlightInstanceResponse updateFlightInstance(
            Long id,
            FlightInstanceRequest flightInstanceRequest
    ) throws Exception;

    com.yu.payload.response.SeatInventory inventory(Long airlineId, Long id);

    void changeFare(Long airlineId, Long id, java.math.BigDecimal expected, java.math.BigDecimal fare);

    void deleteFlightInstance(Long id) throws Exception;
}
