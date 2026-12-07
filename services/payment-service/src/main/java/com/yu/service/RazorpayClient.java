package com.yu.service;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Component
public class RazorpayClient {
    public record Order(String id, long amount, String currency) {}
    public record Refund(String id, String status) {}
    private final String key, webhookSecret;
    private final RestClient api;
    private final boolean enabled;

    public RazorpayClient(@Value("${PAYMENT_MODE:simulated}") String mode,
            @Value("${RAZORPAY_KEY_ID:}") String key, @Value("${RAZORPAY_KEY_SECRET:}") String secret,
            @Value("${RAZORPAY_WEBHOOK_SECRET:}") String webhookSecret) {
        this.key = key;
        this.webhookSecret = webhookSecret;
        enabled = mode.equals("razorpay-test");
        if ((!enabled && !mode.equals("simulated")) || enabled &&
                (!key.startsWith("rzp_test_") || secret.isBlank() || webhookSecret.isBlank())) {
            throw new IllegalArgumentException("Invalid payment mode or incomplete Razorpay test credentials");
        }
        var timeout = new SimpleClientHttpRequestFactory();
        timeout.setConnectTimeout(3000);
        timeout.setReadTimeout(5000);
        api = RestClient.builder().baseUrl("https://api.razorpay.com/v1").requestFactory(timeout)
                .defaultHeaders(headers -> headers.setBasicAuth(key, secret)).build();
    }
    public boolean enabled() { return enabled; }
    public String publicKey() { return key; }
    public Order order(String booking, long amount) {
        var order = api.post().uri("/orders").body(Map.of("receipt",booking,"amount",amount,"currency","USD"))
                .retrieve().requiredBody(Order.class);
        if (order.id()==null || order.amount()!=amount || !"USD".equals(order.currency()))
            throw new IllegalStateException("Unexpected provider order");
        return order;
    }
    public void refund(String booking, String payment, long amount) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        Refund refund = api.post().uri("/payments/{id}/refund",payment).header("X-Refund-Idempotency",booking)
                .body(Map.of("amount",amount)).retrieve().requiredBody(Refund.class);
        if (!"processed".equals(refund.status())) {
            refund = api.get().uri("/refunds/{id}",refund.id()).retrieve().requiredBody(Refund.class);
            if (!"processed".equals(refund.status())) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }
    public void verify(byte[] payload, String signature) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            if (signature == null || !signature.matches("[0-9a-fA-F]{64}") ||
                    !MessageDigest.isEqual(mac.doFinal(payload),HexFormat.of().parseHex(signature)))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        } catch (GeneralSecurityException ex) { throw new IllegalStateException(ex); }
    }
}
