package com.yu.client;

import com.yu.payload.response.AircraftResponse;
import com.yu.payload.response.AirportResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CatalogClient {
    private final RestClient core;
    private final RestClient location;

    public CatalogClient(@Value("${catalog.core-url:http://localhost:5002}") String coreUrl,
                         @Value("${catalog.location-url:http://localhost:5004}") String locationUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(3000);
        core = RestClient.builder().requestFactory(factory).baseUrl(coreUrl).build();
        location = RestClient.builder().requestFactory(factory).baseUrl(locationUrl).build();
    }

    public AircraftResponse aircraft(long id) {
        return fetch(core, "/api/aircrafts/{id}", id, AircraftResponse.class);
    }

    public AirportResponse airport(long id) {
        return fetch(location, "/api/airports/{id}", id, AirportResponse.class);
    }

    private <T> T fetch(RestClient client, String path, long id, Class<T> type) {
        try {
            return client.get().uri(path, id).retrieve().requiredBody(type);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Catalog lookup failed", e);
        }
    }
}
