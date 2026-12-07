package com.yu.payload.response;

import java.math.BigDecimal;
import java.time.Instant;

public record ReservationQuote(String id,long flightId,String flightNumber,String departure,
                               BigDecimal fareUsd,int initialSeats,Instant validUntil) {}
