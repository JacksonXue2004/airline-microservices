package com.yu.controller;

import com.yu.payload.response.ReservationQuote;
import com.yu.service.FareService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class FareController {
    private final FareService service;
    @PostMapping("/internal/quotes/{flightId}")
    public ReservationQuote create(@PathVariable long flightId) { return service.quote(flightId); }
}
