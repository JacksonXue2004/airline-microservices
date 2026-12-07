package com.yu.service;

import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.beans.factory.annotation.Value;

@Service
public class PaymentSaga {
    private final JdbcTemplate db;
    private final RestClient inventory,payment;
    public PaymentSaga(JdbcTemplate db,@Value("${inventory.url:http://inventory:5011}") String inv,
                       @Value("${payment.url:http://payment:5013}") String pay) {
        this.db=db;
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        inventory=RestClient.builder().requestFactory(factory).baseUrl(inv).build();
        payment=RestClient.builder().requestFactory(factory).baseUrl(pay).build();
    }
    @Bean
    static DefaultErrorHandler sagaRetries() {
        return new DefaultErrorHandler(new FixedBackOff(2000,FixedBackOff.UNLIMITED_ATTEMPTS));
    }
    @KafkaListener(id="payment-results",topics="airline.payment.result.v1",groupId="booking-saga-v1",autoStartup="false")
    public void consume(ConsumerRecord<String,String> event) {
        String id=UUID.fromString(event.key()).toString();
        boolean paid=switch(event.value()) {
            case "PAID" -> true;
            case "FAILED" -> false;
            default -> throw new IllegalStateException("Unexpected payment outcome");
        };
        String state=db.queryForObject("SELECT state FROM booking WHERE id=?",String.class,id);
        boolean cancelling="CANCEL_PENDING".equals(state) || "CANCELLED".equals(state);
        if(!"HELD".equals(state) && !"REFUND_PENDING".equals(state) && !(paid && cancelling)) return;
        boolean confirmed=inventory.put().uri("/internal/holds/{id}/settle?paid={paid}",id,paid && !cancelling)
                .retrieve().requiredBody(Boolean.class);
        if(paid && !confirmed) {
            db.update("UPDATE booking SET state='REFUND_PENDING' WHERE id=? AND state IN ('HELD','CANCEL_PENDING','CANCELLED')",id);
            payment.put().uri("/internal/payments/{id}/refund",id).retrieve().toBodilessEntity();
            db.update("UPDATE booking SET state='REFUNDED' WHERE id=? AND state='REFUND_PENDING'",id);
        } else {
            db.update("UPDATE booking SET state=? WHERE id=? AND state='HELD'",confirmed?"CONFIRMED":"PAYMENT_FAILED",id);
        }
    }
}
