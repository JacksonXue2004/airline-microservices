package com.yu.service;

import com.yu.controller.RazorpayController;
import com.yu.repository.RazorpayRepository;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RazorpayWebhookTest {
    private final RazorpayRepository orders=mock(RazorpayRepository.class);
    private final RazorpayClient client=new RazorpayClient("razorpay-test","rzp_test_fixture","fixture","local-hook");
    private final PaymentService payments=new PaymentService(mock(JdbcTemplate.class),client,orders,"http://localhost");
    private final RazorpayController controller=new RazorpayController(client,payments,new ObjectMapper());
    private final byte[] body="""
            {"event":"payment.captured","payload":{"payment":{"entity":{"order_id":"order_A","id":"pay_A",
            "status":"captured","amount":12005,"currency":"USD"}}}}
            """.getBytes(StandardCharsets.UTF_8);

    private String sign(byte[] bytes) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("local-hook".getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(bytes));
    }
    @Test void modifiedBodyRejectedBeforeLookup() throws Exception {
        String signature=sign(body);
        body[0]=' ';
        assertEquals(401,assertThrows(ResponseStatusException.class,()->controller.webhook(body,signature)).getStatusCode().value());
        verifyNoInteractions(orders);
    }
    @Test void repeatedCapturePublishesOnce() throws Exception {
        var pending=new RazorpayRepository.Checkout("booking","order_A",null,12005);
        var paid=new RazorpayRepository.Checkout("booking","order_A","pay_A",12005);
        when(orders.lockOrder("order_A")).thenReturn(pending,paid);
        controller.webhook(body,sign(body));
        controller.webhook(body,sign(body));
        verify(orders,times(1)).capture(pending,"pay_A");
        verify(orders,never()).capture(paid,"pay_A");
    }
    @Test void amountMustMatchLockedFare() {
        var pending=new RazorpayRepository.Checkout("booking","order_A",null,400);
        when(orders.lockOrder("order_A")).thenReturn(pending);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->controller.webhook(body,sign(body))).getStatusCode().value());
        verify(orders,never()).capture(any(),any());
    }
}
