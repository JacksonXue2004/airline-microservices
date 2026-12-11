package com.yu.service;

import com.yu.repository.BookingRepository;
import com.yu.repository.BookingRepository.Booking;
import com.yu.payload.response.ReservationQuote;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BookingService {
    private final BookingRepository repo;
    private final RestClient fare, inventory;
    public BookingService(BookingRepository repo,@Value("${fare.url:http://fare:5010}") String fareUrl,
                          @Value("${inventory.url:http://inventory:5011}") String inventoryUrl) {
        this.repo=repo;
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(5000);
        fare=RestClient.builder().baseUrl(fareUrl).requestFactory(factory).build();
        inventory=RestClient.builder().baseUrl(inventoryUrl).requestFactory(factory).build();
    }
    public Booking reserve(long user,UUID key,long flightId,String email) {
        try {
            if(repo.byKey(user,key).isEmpty()) {
                var quote=fare.post().uri("/internal/quotes/{flight}",flightId).retrieve().requiredBody(ReservationQuote.class);
                repo.create(user,key,quote,email);
            }
            var booking=repo.byKey(user,key).orElseThrow();
            if(booking.flightId()!=flightId) throw new ResponseStatusException(HttpStatus.CONFLICT,"Key already used for another flight");
            if(booking.state().equals("PENDING")) {
                var request=Map.of("flightId",flightId,"initialSeats",booking.initialSeats(),
                        "expiresAt",booking.expiresAt(),"quoteUntil",booking.quoteUntil());
                boolean accepted=inventory.put().uri("/internal/holds/{id}",booking.id()).body(request).retrieve().requiredBody(Boolean.class);
                repo.decide(booking.id(),accepted);
                booking=repo.byKey(user,key).orElseThrow();
            }
            // A replay after payment returns the confirmed booking, like any other replay of the same request.
            if(!booking.state().equals("HELD") && !booking.state().equals("CONFIRMED"))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Seat unavailable or hold expired");
            return booking;
        } catch(HttpClientErrorException.Conflict unavailable) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Departure unavailable",unavailable);
        } catch(HttpClientErrorException.NotFound missing) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Departure not found",missing);
        } catch(RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Retry with the same request key",unavailable);
        }
    }
    public Booking cancel(long user, UUID id) {
        repo.requestCancellation(user,id);
        Booking booking=get(user,id);
        if ("CANCEL_PENDING".equals(booking.state())) {
            release(id.toString());
            booking=get(user,id);
        }
        if (!Set.of("CANCEL_PENDING","CANCELLED","REFUND_PENDING","REFUNDED").contains(booking.state()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Only an active hold can be cancelled");
        return booking;
    }

    private boolean release(String id) {
        try {
            boolean sold=inventory.put().uri("/internal/holds/{id}/settle?paid=false",id)
                    .retrieve().requiredBody(Boolean.class);
            repo.finishCancellation(id,sold);
            return true;
        } catch (RestClientException unavailable) {
            return false;
        }
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=3000)
    public void retryCancellations() {
        for (String id:repo.pendingCancellations())
            if (!release(id)) break;
    }

    public List<Booking> list(long user) { return repo.list(user); }
    public Booking get(long user,UUID id) {
        return repo.byId(user,id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
