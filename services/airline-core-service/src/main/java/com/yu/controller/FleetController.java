package com.yu.controller;

import com.yu.service.AircraftService;
import com.yu.payload.request.AircraftRequest;
import com.yu.payload.response.AircraftResponse;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/fleet")
@RequiredArgsConstructor
public class FleetController {
    private final AircraftService aircraft;

    @GetMapping
    public List<AircraftResponse> list(@RequestHeader("X-Airline-Id") Long airline) {
        return aircraft.fleet(airline);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AircraftResponse register(@RequestHeader("X-Airline-Id") Long airline,@Valid @RequestBody AircraftRequest request) {
        return aircraft.register(airline,request);
    }
}
