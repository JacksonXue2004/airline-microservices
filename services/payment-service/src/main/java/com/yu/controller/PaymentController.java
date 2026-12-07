package com.yu.controller;

import com.yu.service.PaymentService;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
public class PaymentController {
    private final PaymentService payments;
    public PaymentController(PaymentService payments) { this.payments=payments; }
    public enum Outcome { SUCCESS, FAILURE }
    @PostMapping("/api/payments/{id}")
    public PaymentService.Receipt simulate(@PathVariable UUID id,@RequestHeader("X-User-Id") long user,@RequestParam Outcome outcome) {
        return payments.simulate(id,user,outcome==Outcome.SUCCESS);
    }
    @PutMapping("/internal/payments/{id}/refund")
    public void refund(@PathVariable UUID id) { payments.refund(id); }
}
