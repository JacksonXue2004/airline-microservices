package com.yu.service;

import com.yu.repository.TicketEmailRepository;
import com.yu.repository.TicketEmailRepository.Email;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.mail.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.databind.ObjectMapper;

@Service
public class TicketNotificationService {
    public record Notice(String recipient,String document) {}
    private static final Logger log=LoggerFactory.getLogger(TicketNotificationService.class);
    private final TicketEmailRepository emails;
    private final ObjectMapper json;
    private final MailSender sender;
    private final String from;
    public TicketNotificationService(TicketEmailRepository emails,ObjectMapper json,MailSender sender,
                                     @Value("${ticket.mail.from:tickets@airline.example}") String from) {
        this.emails=emails;
        this.json=json;
        this.sender=sender;
        this.from=from;
    }
    @Bean
    static DefaultErrorHandler retryInbox() {
        return new DefaultErrorHandler(new FixedBackOff(2000,FixedBackOff.UNLIMITED_ATTEMPTS));
    }
    @KafkaListener(topics="airline.ticket.issued.v1",groupId="ticket-email-v1")
    public void receive(ConsumerRecord<String,String> event) {
        Notice notice=json.readValue(event.value(),Notice.class);
        emails.enqueue(new Email(UUID.fromString(event.key()),notice.recipient(),notice.document()));
    }
    @Scheduled(fixedDelay=2000)
    public void deliver() {
        for (var email:emails.ready()) {
            var message=new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email.recipient());
            message.setSubject("Your e-ticket ET-"+email.id());
            message.setText(email.document());
            try {
                sender.send(message);
            } catch (MailException unavailable) {
                log.warn("Ticket {} email deferred ({})",email.id(),unavailable.getClass().getSimpleName());
                emails.defer(email.id());
                continue;
            }
            emails.sent(email.id());
        }
    }
}
