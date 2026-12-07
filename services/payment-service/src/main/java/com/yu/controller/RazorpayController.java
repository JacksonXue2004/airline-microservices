package com.yu.controller;

import com.yu.service.PaymentService;
import com.yu.service.RazorpayClient;
import tools.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class RazorpayController {
    private final RazorpayClient provider;
    private final PaymentService payments;
    private final ObjectMapper json;
    public RazorpayController(RazorpayClient provider, PaymentService payments, ObjectMapper json) {
        this.provider=provider;
        this.payments=payments;
        this.json=json;
    }
    @GetMapping("/mode")
    public Map<String,String> mode() {
        return Map.of("mode",provider.enabled() ? "razorpay-test" : "simulated");
    }
    @PostMapping("/{id}/checkout")
    public PaymentService.Checkout checkout(@PathVariable UUID id,@RequestHeader("X-User-Id") long user) {
        return payments.checkout(id,user);
    }
    @PostMapping("/razorpay/webhook")
    public void webhook(@RequestBody byte[] body,@RequestHeader(value="X-Razorpay-Signature",required=false) String signature) {
        provider.verify(body,signature);
        var event=json.readTree(body);
        if ("payment.captured".equals(event.path("event").asString())) {
            var payment=event.path("payload").path("payment").path("entity");
            if ("captured".equals(payment.path("status").asString()))
                payments.capture(payment.path("order_id").asString(),payment.path("id").asString(),
                        payment.path("amount").asLong(),payment.path("currency").asString());
        }
    }
}
