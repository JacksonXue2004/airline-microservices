package com.yu.controller;

import com.yu.service.InventoryService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class InventoryController {
    private final InventoryService service;
    @GetMapping("/internal/inventory/{flightId}")
    public com.yu.payload.response.SeatInventory snapshot(@PathVariable long flightId,@RequestParam int initialSeats) {
        return service.snapshot(flightId,initialSeats);
    }
    @PutMapping("/internal/holds/{booking}/settle")
    public boolean settle(@PathVariable UUID booking,@RequestParam boolean paid) {
        return service.settle(booking,paid);
    }
    @PutMapping("/internal/holds/{booking}")
    public boolean reserve(@PathVariable UUID booking,@RequestBody InventoryService.Request request) {
        return service.reserve(booking,request);
    }
}
