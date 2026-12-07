package com.yu.service;

import java.math.BigDecimal;

public record ElectronicTicket(String id,String flight,String departure,BigDecimal fareUsd) {
    public String document() {
        return """
                ELECTRONIC TICKET
                Ticket number: ET-%s
                Flight: %s
                Scheduled departure: %s
                Fare paid: USD %s
                Reservation: %s
                """.formatted(id,flight,departure,fareUsd.toPlainString(),id);
    }
}
