package com.yu.service;

import com.yu.payload.response.FlightInstanceResponse;
import com.yu.payload.response.ReservationQuote;
import com.yu.enums.FlightStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import java.sql.Timestamp;
import java.time.*;
import java.util.UUID;

@Service
public class FareService {
    private final JdbcTemplate db;
    private final RestClient flights;
    public FareService(JdbcTemplate db,@Value("${flight.url:http://flight:5005}") String url) {
        this.db=db;
        var factory=new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        this.flights=RestClient.builder().requestFactory(factory).baseUrl(url).build();
    }
    public ReservationQuote quote(long flightId) {
        FlightInstanceResponse flight;
        try {
            flight=flights.get().uri("/api/flight-instances/{id}",flightId).retrieve().requiredBody(FlightInstanceResponse.class);
        } catch(org.springframework.web.client.HttpClientErrorException.NotFound missing) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Departure not found");
        }
        if (!Boolean.TRUE.equals(flight.getIsActive()) || flight.getStatus()!=FlightStatus.SCHEDULED ||
                flight.getFareUsd()==null || flight.getAvailableSeats()==null ||
                !flight.getDepartureDateTime().toLocalDate().isAfter(LocalDate.now(ZoneOffset.UTC))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Departure unavailable for advance reservation");
        }
        var quote=new ReservationQuote(UUID.randomUUID().toString(),flightId,flight.getFlightNumber(),
                flight.getDepartureDateTime().toString(),flight.getFareUsd(),flight.getAvailableSeats(),Instant.now().plusSeconds(120));
        db.update("INSERT INTO quote VALUES (?,?,?,?)",quote.id(),flightId,quote.fareUsd(),Timestamp.from(quote.validUntil()));
        return quote;
    }
}
