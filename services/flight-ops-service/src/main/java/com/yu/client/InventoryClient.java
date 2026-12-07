package com.yu.client;

import com.yu.payload.response.SeatInventory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

@Component
public class InventoryClient {
    private final RestClient inventory;

    public InventoryClient(@Value("${inventory.url:http://inventory:5011}") String url) {
        var timeouts=new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(1500);
        timeouts.setReadTimeout(2500);
        inventory=RestClient.builder().baseUrl(url).requestFactory(timeouts).build();
    }

    public SeatInventory snapshot(long id,int initialSeats) {
        try {
            return inventory.get().uri("/internal/inventory/{id}?initialSeats={capacity}",id,initialSeats)
                    .retrieve().requiredBody(SeatInventory.class);
        } catch (RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Seat inventory unavailable",unavailable);
        }
    }
}
