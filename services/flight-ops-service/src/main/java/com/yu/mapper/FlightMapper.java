package com.yu.mapper;


import com.yu.model.Flight;
import com.yu.payload.request.FlightRequest;
import com.yu.payload.response.AircraftResponse;
import com.yu.payload.response.AirlineResponse;
import com.yu.payload.response.AirportResponse;
import com.yu.payload.response.FlightResponse;

public class FlightMapper {

    public static Flight toEntity(FlightRequest flightRequest){
        if (flightRequest == null) return null;

        return Flight.builder()
                .flightNumber(flightRequest.getFlightNumber())
                .aircraftId(flightRequest.getAircraftId())
                .departureAirportId(flightRequest.getDepartureAirportId())
                .arrivalAirportId(flightRequest.getArrivalAirportId())
                .build();
    }

    public static FlightResponse toResponse(Flight flight,
                                            AircraftResponse aircraftResponse,
                                            AirlineResponse airlineResponse,
                                            AirportResponse departureAirport,
                                            AirportResponse arrivalAirport){
        if (flight == null) return null;

        return FlightResponse.builder()
                .id(flight.getId())
                .flightNumber(flight.getFlightNumber())
                .airline(airlineResponse)
                .aircraft(aircraftResponse)
                .departureAirport(departureAirport)
                .arrivalAirport(arrivalAirport)
                .status(flight.getStatus())
                .createdAt(flight.getCreatedAt())
                .updatedAt(flight.getUpdatedAt())
                .build();
    }

    public static void updateEntity(FlightRequest flightRequest, Flight existing){

        if (flightRequest == null || existing == null) return;

        if (flightRequest.getFlightNumber() != null) existing.setFlightNumber(flightRequest.getFlightNumber());

        if (flightRequest.getAircraftId() != null) existing.setAircraftId(flightRequest.getAircraftId());

        if (flightRequest.getDepartureAirportId() != null) existing.setDepartureAirportId(flightRequest.getDepartureAirportId());

        if (flightRequest.getArrivalAirportId() != null) existing.setArrivalAirportId(flightRequest.getArrivalAirportId());

        if (flightRequest.getStatus() != null) existing.setStatus(flightRequest.getStatus());
    }
}
