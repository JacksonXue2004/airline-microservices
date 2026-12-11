package com.yu.service;

import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.beans.factory.annotation.Value;

@Service
public class PaymentSaga {
    private static final Logger log=LoggerFactory.getLogger(PaymentSaga.class);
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
        // A result that can never be applied is logged and skipped. Retrying it would hold up every
        // result behind it on the partition; failures that can clear (HTTP, database) are still retried.
        String id;
        try {
            id=UUID.fromString(String.valueOf(event.key())).toString();
        } catch(IllegalArgumentException malformed) {
            log.warn("Skipping payment result with booking id {} at offset {}",event.key(),event.offset());
            return;
        }
        Boolean outcome=switch(String.valueOf(event.value())) {
            case "PAID" -> true;
            case "FAILED" -> false;
            default -> null;
        };
        var states=db.queryForList("SELECT state FROM booking WHERE id=?",String.class,id);
        if(outcome==null || states.isEmpty()) {
            log.warn("Skipping payment result {} for booking {}",event.value(),id);
            return;
        }
        boolean paid=outcome;
        String state=states.get(0);
        boolean cancelling="CANCEL_PENDING".equals(state) || "CANCELLED".equals(state);
        if(!"HELD".equals(state) && !"REFUND_PENDING".equals(state) && !(paid && cancelling)) return;
        boolean confirmed=inventory.put().uri("/internal/holds/{id}/settle?paid={paid}",id,paid && !cancelling)
                .retrieve().requiredBody(Boolean.class);
        if(paid && !confirmed) {
            db.update("UPDATE booking SET state='REFUND_PENDING' WHERE id=? AND state IN ('HELD','CANCEL_PENDING','CANCELLED')",id);
            refund(id);
        } else {
            db.update("UPDATE booking SET state=? WHERE id=? AND state='HELD'",confirmed?"CONFIRMED":"PAYMENT_FAILED",id);
        }
    }

    // Refunds that failed are retried here, not by redelivering the payment result, so a refund the
    // payment service keeps rejecting cannot hold up the results queued behind it.
    @Scheduled(fixedDelay=5000)
    public void retryRefunds() {
        for(String id:db.queryForList("SELECT id FROM booking WHERE state='REFUND_PENDING' ORDER BY expires_at LIMIT 50",String.class))
            if(!refund(id)) break;
    }

    private boolean refund(String id) {
        try {
            payment.put().uri("/internal/payments/{id}/refund",id).retrieve().toBodilessEntity();
        } catch(RestClientException failed) {
            log.warn("Refund for booking {} failed and will be retried: {}",id,failed.getMessage());
            return false;
        }
        db.update("UPDATE booking SET state='REFUNDED' WHERE id=? AND state='REFUND_PENDING'",id);
        return true;
    }
}
