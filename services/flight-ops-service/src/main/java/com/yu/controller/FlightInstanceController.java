package com.yu.controller;

import com.yu.payload.request.FlightInstanceRequest;
import com.yu.payload.response.ApiResponse;
import com.yu.payload.response.FlightInstanceResponse;
import com.yu.service.FlightInstanceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/flight-instances")
public class FlightInstanceController {


    private final FlightInstanceService flightInstanceService;

    @GetMapping("/search")
    public Page<FlightInstanceResponse> search(@RequestParam String origin, @RequestParam String destination,
                                                @RequestParam LocalDate date, Pageable pageable) {
        return flightInstanceService.search(origin, destination, date, pageable);
    }

    @PostMapping
    public ResponseEntity<FlightInstanceResponse> createFlightInstance(
            @RequestHeader("X-Airline-Id") Long airlineId,
            @Valid @RequestBody FlightInstanceRequest flightInstanceRequest
    ) throws Exception {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                flightInstanceService.createFlightInstance(airlineId, flightInstanceRequest)
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<FlightInstanceResponse> getFlightById(
            @PathVariable Long id
    ) throws Exception {
        return ResponseEntity.ok(flightInstanceService.getFlightInstanceById(id));
    }

    @GetMapping
    public ResponseEntity<Page<FlightInstanceResponse>> getByAirlineId(
            @RequestHeader("X-Airline-Id") Long airlineId,
            @RequestParam(required = false) Long departureAirportId,
            @RequestParam(required = false) Long arrivalAirportId,
            @RequestParam(required = false) Long flightId,
            @RequestParam(required = false) LocalDate onDate,
            Pageable pageable
    ){
        return ResponseEntity.ok(flightInstanceService.getByAirlineId(
                airlineId,
                departureAirportId,
                arrivalAirportId,
                flightId,
                onDate,
                pageable
        ));
    }

    public record FareChange(
            @jakarta.validation.constraints.Digits(integer=8, fraction=2) java.math.BigDecimal expectedFareUsd,
            @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive
            @jakarta.validation.constraints.Digits(integer=8, fraction=2) java.math.BigDecimal fareUsd) {}

    @PatchMapping("/{id}/fare")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeFare(@RequestHeader("X-Airline-Id") Long airlineId, @PathVariable Long id,
                           @Valid @RequestBody FareChange request) {
        flightInstanceService.changeFare(airlineId, id, request.expectedFareUsd(), request.fareUsd());
    }

    @GetMapping("/{id}/inventory")
    public ResponseEntity<com.yu.payload.response.SeatInventory> inventory(@RequestHeader("X-Airline-Id") Long airlineId,
                                                                       @PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(flightInstanceService.inventory(airlineId,id));
    }
    @PutMapping("/{id}")
    public ResponseEntity<FlightInstanceResponse> updateFlightInstance(
            @PathVariable Long id,
            @RequestBody FlightInstanceRequest flightInstanceRequest
    ) throws Exception {
        return ResponseEntity.ok(flightInstanceService.updateFlightInstance(
                id,
                flightInstanceRequest
        ));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse> deleteFlightInstance(
            @PathVariable Long id
    ) throws Exception {
        flightInstanceService.deleteFlightInstance(id);
        ApiResponse apiResponse = new ApiResponse("flight instance deleted");
        return ResponseEntity.ok(apiResponse);
    }
}
