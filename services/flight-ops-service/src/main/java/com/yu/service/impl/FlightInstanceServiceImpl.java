package com.yu.service.impl;

import com.yu.mapper.FlightInstanceMapper;
import com.yu.mapper.FlightMapper;
import com.yu.model.Flight;
import com.yu.model.FlightInstance;
import com.yu.payload.request.FlightInstanceRequest;
import com.yu.payload.response.*;
import com.yu.repository.FlightInstanceRepository;
import com.yu.repository.FlightRepository;
import com.yu.service.FlightInstanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class FlightInstanceServiceImpl implements FlightInstanceService {

    private final com.yu.service.FlightSearchCache cache;
    private final FlightRepository flightRepository;
    private final com.yu.client.CatalogClient catalog;

    @Override
    public Page<FlightInstanceResponse> search(String origin, String destination, LocalDate date, Pageable pageable) {
        String from = origin.trim().toUpperCase(java.util.Locale.ROOT);
        String to = destination.trim().toUpperCase(java.util.Locale.ROOT);
        return cache.find(from, to, date, pageable, () -> flightInstanceRepository.search(from, to,
                date.atStartOfDay(), date.plusDays(1).atStartOfDay(), pageable).map(this::convertToFlightInstanceResponse));
    }
    private final FlightInstanceRepository flightInstanceRepository;

    @Override
    public FlightInstanceResponse createFlightInstance(Long airlineId, FlightInstanceRequest flightInstanceRequest) throws Exception {
        Flight flight = flightRepository.findById(flightInstanceRequest.getFlightId()).orElseThrow(
                () -> new Exception("Flight not found with given flightId")
        );
        if (!airlineId.equals(flight.getAirlineId())) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Flight belongs to another airline");
        AircraftResponse aircraftResponse = catalog.aircraft(flight.getAircraftId());
        if (!airlineId.equals(aircraftResponse.getAirlineId()) || aircraftResponse.getTotalSeats() < 1)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "Aircraft must belong to the airline and have configured seats");
        flightInstanceRequest.setDepartureAirportId(flight.getDepartureAirportId());
        flightInstanceRequest.setArrivalAirportId(flight.getArrivalAirportId());

        FlightInstance flightInstance = FlightInstanceMapper.toEntity(flightInstanceRequest, flight);
        flightInstance.setOriginCode(catalog.airport(flight.getDepartureAirportId()).getIataCode());
        flightInstance.setDestinationCode(catalog.airport(flight.getArrivalAirportId()).getIataCode());
        flightInstance.setAircraftModel(aircraftResponse.getModel());
        flightInstance.setFareUsd(flightInstanceRequest.getFareUsd() == null ?
                new java.math.BigDecimal("200.00") : flightInstanceRequest.getFareUsd());
        if (flightInstance.getScheduleId() == null) flightInstance.setScheduleId(flight.getId());
        flightInstance.setTotalSeats(aircraftResponse.getTotalSeats());
        flightInstance.setAvailableSeats(aircraftResponse.getTotalSeats());
        FlightInstance saved = flightInstanceRepository.save(flightInstance);
        cache.invalidate();


        return convertToFlightInstanceResponse(saved);
    }

    @Override
    public FlightInstanceResponse getFlightInstanceById(Long id) throws Exception {
        FlightInstance flightInstance = flightInstanceRepository.findById(id).orElseThrow(
                () -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Flight instance " + id + " not found")
        );
        return convertToFlightInstanceResponse(flightInstance);
    }

    @Override
    public Page<FlightInstanceResponse> getByAirlineId(Long airlineId,
                                                       Long departureAirportId,
                                                       Long arrivalAirportId,
                                                       Long flightId,
                                                       LocalDate onDate,
                                                       Pageable pageable) {
        LocalDateTime start = onDate != null ? onDate.atStartOfDay() : null;
        LocalDateTime end = onDate != null ? onDate.plusDays(1).atStartOfDay() : null;
        return flightInstanceRepository.findByAirlineId(
                airlineId,
                departureAirportId,
                arrivalAirportId,
                flightId,
                start,
                end,
                pageable
        ).map(this::convertToFlightInstanceResponse);
    }

    @Override
    public FlightInstanceResponse updateFlightInstance(Long id, FlightInstanceRequest flightInstanceRequest) throws Exception {
        FlightInstance existing = flightInstanceRepository.findById(id).orElseThrow(
                () -> new Exception("flight instance not found")
        );

        FlightInstanceMapper.updateEntity(flightInstanceRequest, existing);
        if (flightInstanceRequest.getDepartureAirportId() != null)
            existing.setOriginCode(catalog.airport(existing.getDepartureAirportId()).getIataCode());
        if (flightInstanceRequest.getArrivalAirportId() != null)
            existing.setDestinationCode(catalog.airport(existing.getArrivalAirportId()).getIataCode());

        FlightInstance updated = flightInstanceRepository.save(existing);
        cache.invalidate();
        return convertToFlightInstanceResponse(updated);
    }

    @Override
    public void deleteFlightInstance(Long id) throws Exception {

        FlightInstance flightInstance = flightInstanceRepository.findById(id).orElseThrow(
                () -> new Exception("flight instance not found")
        );
        flightInstanceRepository.delete(flightInstance);
        cache.invalidate();
    }

    private final com.yu.client.InventoryClient inventoryClient;

    @Override
    public SeatInventory inventory(Long airlineId, Long id) {
        var departure=flightInstanceRepository.findByIdAndAirlineId(id,airlineId).orElseThrow(
                () -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        return inventoryClient.snapshot(id,departure.getAvailableSeats());
    }

    @Override
    public void changeFare(Long airlineId, Long id, java.math.BigDecimal expected, java.math.BigDecimal fare) {
        if (flightInstanceRepository.changeFare(id, airlineId, expected, fare) == 0) {
            if (!flightInstanceRepository.existsByIdAndAirlineId(id, airlineId)) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
            }
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "Fare has changed. Reload the departure before editing.");
        }
        cache.invalidate();
    }

    private FlightInstanceResponse convertToFlightInstanceResponse(FlightInstance flightInstance) {

        AirlineResponse airlineResponse = AirlineResponse.builder()
                .id(flightInstance.getAirlineId())
                .build();
        AirportResponse departureAirport = AirportResponse.builder()
                .id(flightInstance.getDepartureAirportId())
                .iataCode(flightInstance.getOriginCode())
                .build();

        AirportResponse arrivalAirport = AirportResponse.builder()
                .id(flightInstance.getArrivalAirportId())
                .iataCode(flightInstance.getDestinationCode())
                .build();

        AircraftResponse aircraftResponse = AircraftResponse.builder()
                .id(flightInstance.getFlight().getAircraftId())
                .build();

        return FlightInstanceMapper.toResponse(
                flightInstance,
                aircraftResponse,
                airlineResponse,
                departureAirport,
                arrivalAirport
        );
    }
}
