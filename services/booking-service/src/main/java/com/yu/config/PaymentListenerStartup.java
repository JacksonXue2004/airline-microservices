package com.yu.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
public class PaymentListenerStartup {
    private final KafkaListenerEndpointRegistry registry;

    public PaymentListenerStartup(KafkaListenerEndpointRegistry registry) {
        this.registry = registry;
    }

    // A broker without a DNS entry must not prevent the booking HTTP API from starting.
    @Scheduled(initialDelay = 2000, fixedDelay = 5000)
    public void startConsumer() {
        var listener = registry.getListenerContainer("payment-results");
        if (listener != null && !listener.isRunning()) {
            listener.start();
        }
    }
}
