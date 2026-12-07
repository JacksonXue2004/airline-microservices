package com.yu.mapper;


import com.yu.enums.FlightStatus;
import com.yu.model.Flight;
import com.yu.model.FlightInstance;
import com.yu.payload.request.FlightInstanceRequest;
import com.yu.payload.response.AircraftResponse;
import com.yu.payload.response.AirlineResponse;
import com.yu.payload.response.AirportResponse;
import com.yu.payload.response.FlightInstanceResponse;

public class FlightInstanceMapper {

    public static FlightInstance toEntity(FlightInstanceRequest flightInstanceRequest,
                                          Flight flight){
        if (flight == null) return null;

        return FlightInstance.builder()
                .flight(flight)
                .airlineId(flight.getAirlineId())
                .scheduleId(flightInstanceRequest.getScheduleId())
                .departureAirportId(
                        flightInstanceRequest.getDepartureAirportId() != null ? flightInstanceRequest.getDepartureAirportId() : null
                )
                .arrivalAirportId(
                        flightInstanceRequest.getArrivalAirportId() != null ? flightInstanceRequest.getArrivalAirportId() : null
                )
                .departureDateTime(flightInstanceRequest.getDepartureDateTime())
                .arrivalDateTime(flightInstanceRequest.getArrivalDateTime())
                .status(FlightStatus.SCHEDULED)
                .minAdvanceBookingDays(flightInstanceRequest.getMinAdvanceBookingDays())
                .maxAdvanceBookingDays(flightInstanceRequest.getMaxAdvanceBookingDays())
                .isActive(flightInstanceRequest.getIsActive() != null ? flightInstanceRequest.getIsActive() : true)
                .build();
    }

    public static FlightInstanceResponse toResponse(FlightInstance flightInstance,
                                                    AircraftResponse aircraftResponse,
                                                    AirlineResponse airlineResponse,
                                                    AirportResponse departureAirport,
                                                    AirportResponse arrivalAirport){
        if (flightInstance == null) return null;

        return FlightInstanceResponse.builder()
                .id(flightInstance.getId())
                .flightId(flightInstance.getFlight() != null ? flightInstance.getFlight().getId() : null)
                .flightNumber(flightInstance.getFlight() != null ? flightInstance.getFlight().getFlightNumber() : null)
                .aircraftId(flightInstance.getFlight().getAircraftId())
                .aircraftModel(flightInstance.getAircraftModel())
                .fareUsd(flightInstance.getFareUsd())
                .aircraftCode(aircraftResponse.getCode())
                .airlineId(flightInstance.getAirlineId())
                .airlineName(airlineResponse.getName())
                .airlineLogo(airlineResponse.getLogoUrl())
                .departureAirport(departureAirport)
                .arrivalAirport(arrivalAirport)
                .departureDateTime(flightInstance.getDepartureDateTime())
                .arrivalDateTime(flightInstance.getArrivalDateTime())
                .formattedDuration(flightInstance.getFormatedDuration())
                .totalSeats(flightInstance.getTotalSeats())
                .availableSeats(flightInstance.getAvailableSeats())
                .status(flightInstance.getStatus())
                .minAdvanceBookingDays(flightInstance.getMinAdvanceBookingDays())
                .maxAdvanceBookingDays(flightInstance.getMaxAdvanceBookingDays())
                .isActive(flightInstance.getIsActive())
                .build();
    }

    public static void updateEntity(FlightInstanceRequest flightInstanceRequest, FlightInstance flightInstance){
        if (flightInstance == null || flightInstanceRequest == null) return;

        if (flightInstanceRequest.getDepartureAirportId() != null) flightInstance.setDepartureAirportId(flightInstanceRequest.getDepartureAirportId());
        if (flightInstanceRequest.getArrivalAirportId() != null) flightInstance.setArrivalAirportId(flightInstanceRequest.getArrivalAirportId());
        if (flightInstanceRequest.getAvailableSeats() != null) flightInstance.setAvailableSeats(flightInstanceRequest.getAvailableSeats());
        if (flightInstanceRequest.getStatus() != null) flightInstance.setStatus(flightInstanceRequest.getStatus());
        if (flightInstanceRequest.getMinAdvanceBookingDays() != null) flightInstance.setMinAdvanceBookingDays(flightInstanceRequest.getMinAdvanceBookingDays());
        if (flightInstanceRequest.getMaxAdvanceBookingDays() != null) flightInstance.setMaxAdvanceBookingDays(flightInstanceRequest.getMaxAdvanceBookingDays());
        if (flightInstanceRequest.getIsActive() != null) flightInstance.setIsActive(flightInstanceRequest.getIsActive());

    }
}
