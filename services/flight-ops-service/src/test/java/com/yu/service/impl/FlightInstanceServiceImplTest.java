package com.yu.service.impl;

import com.yu.client.CatalogClient;
import com.yu.client.InventoryClient;
import com.yu.repository.FlightInstanceRepository;
import com.yu.repository.FlightRepository;
import com.yu.service.FlightSearchCache;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Fare edits use the fare the owner last saw, and only a change that went through clears the search cache. */
class FlightInstanceServiceImplTest {
    private final FlightSearchCache cache = mock(FlightSearchCache.class);
    private final FlightInstanceRepository departures = mock(FlightInstanceRepository.class);
    private final FlightInstanceServiceImpl service = new FlightInstanceServiceImpl(cache, mock(FlightRepository.class),
            mock(CatalogClient.class), departures, mock(InventoryClient.class));
    private final BigDecimal seen = new BigDecimal("199.00"), updated = new BigDecimal("219.00");

    @Test
    void aFareChangeClearsTheSearchCache() {
        when(departures.changeFare(12L, 5L, seen, updated)).thenReturn(1);
        service.changeFare(5L, 12L, seen, updated);
        verify(cache).invalidate();
    }

    @Test
    void aFareThatChangedSinceTheOwnerLoadedItIsAConflict() {
        when(departures.changeFare(12L, 5L, seen, updated)).thenReturn(0);
        when(departures.existsByIdAndAirlineId(12L, 5L)).thenReturn(true);
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> service.changeFare(5L, 12L, seen, updated)).getStatusCode().value());
        verify(cache, never()).invalidate();
    }

    @Test
    void anotherAirlinesDepartureIsNotFound() {
        when(departures.changeFare(12L, 6L, seen, updated)).thenReturn(0);
        when(departures.existsByIdAndAirlineId(12L, 6L)).thenReturn(false);
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> service.changeFare(6L, 12L, seen, updated)).getStatusCode().value());
        verify(cache, never()).invalidate();
    }

    @Test
    void anUnknownDepartureIsNotFound() {
        when(departures.findById(404L)).thenReturn(Optional.empty());
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> service.getFlightInstanceById(404L)).getStatusCode().value());
    }
}
