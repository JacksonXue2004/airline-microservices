package com.yu.service.impl;

import com.yu.enums.FlightStatus;
import com.yu.mapper.FlightMapper;
import com.yu.model.Flight;
import com.yu.payload.request.FlightRequest;
import com.yu.payload.response.AircraftResponse;
import com.yu.payload.response.AirlineResponse;
import com.yu.payload.response.AirportResponse;
import com.yu.payload.response.FlightResponse;
import com.yu.repository.FlightRepository;
import com.yu.service.FlightService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FlightServiceImpl implements FlightService {

    private final com.yu.service.FlightSearchCache cache;
    private final FlightRepository flightRepository;

    @Override
    public FlightResponse createFlight(Long airlineId, FlightRequest flightRequest) throws Exception {
        if (flightRepository.existsByFlightNumber(flightRequest.getFlightNumber())){
            throw new Exception("Flight with already exist");
        }

        Flight flight = FlightMapper.toEntity(flightRequest);
        flight.setAirlineId(airlineId);
        Flight saved = flightRepository.save(flight);
        return convertToFlightResponse(saved);
    }

    @Override
    public Page<FlightResponse> getFlightsByAirline(Long airlineId, Long departureAirportId, Long arrivalAirportId, Pageable pageable) {

        return flightRepository.findByAirlineId(airlineId,
                departureAirportId,
                arrivalAirportId,
                pageable).map(this::convertToFlightResponse);
    }

    @Override
    public FlightResponse getFlightById(Long id) throws Exception {
        Flight flight = flightRepository.findById(id).orElseThrow(
                () -> new Exception("flight not found with given id")
        );
        return convertToFlightResponse(flight);
    }

    @Override
    public FlightResponse updateFlight(Long id, FlightRequest flightRequest) throws Exception {
        Flight existing = flightRepository.findById(id).orElseThrow(
                () -> new Exception("flight not found with given id")
        );
        if (flightRequest.getFlightNumber() != null
        && flightRepository.existsByFlightNumberAndIdNot(flightRequest.getFlightNumber(), id)){
            throw new Exception("flight with id already exist");
        }
        FlightMapper.updateEntity(flightRequest, existing);
        Flight updated = flightRepository.save(existing);
        cache.invalidate();
        return convertToFlightResponse(updated);
    }

    @Override
    public FlightResponse changeStatus(Long id, FlightStatus status) throws Exception {
        Flight existing = flightRepository.findById(id).orElseThrow(
                () -> new Exception("flight not found with given id")
        );
        existing.setStatus(status);
        Flight updated = flightRepository.save(existing);
        cache.invalidate();
        return convertToFlightResponse(updated);
    }

    @Override
    public void deleteFlight(Long airlineId, Long id) throws Exception {
        Flight existing = flightRepository.findByAirlineIdAndId(airlineId, id).orElseThrow(
                () -> new Exception("flight not found with given id")
        );
        flightRepository.delete(existing);
        cache.invalidate();
    }

    public FlightResponse convertToFlightResponse(Flight flight){
        AircraftResponse aircraftResponse = AircraftResponse.builder()
                .id(flight.getAircraftId())
                .build();

        AirlineResponse airlineResponse = AirlineResponse.builder()
                .id(flight.getAirlineId())
                .build();
        AirportResponse departureAirport = AirportResponse.builder()
                .id(flight.getDepartureAirportId())
                .build();

        AirportResponse arrivalAirport = AirportResponse.builder()
                .id(flight.getArrivalAirportId())
                .build();

        return FlightMapper.toResponse(flight,
                aircraftResponse,
                airlineResponse,
                departureAirport,
                arrivalAirport);
    }
}
