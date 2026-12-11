package com.yu.gateway;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The gateway's allow-list, JWT checks and Redis revocation, exercised without a running gateway. */
class AccessFilterTest {
    private static final String SECRET = "gateway-test-secret-with-at-least-32-bytes";
    private static final String BOOKING = "/api/bookings/3f2b6a8e-1c4d-4e5f-9a7b-0c1d2e3f4a5b";
    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    private final ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);
    private final AccessFilter filter = new AccessFilter(SECRET, redis);
    private final AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

    AccessFilterTest() {
        when(redis.hasKey(anyString())).thenReturn(Mono.just(false));
        when(redis.opsForValue()).thenReturn(values);
    }

    private String token(String jti, String role, Long airlineId, Instant expires, SecretKey signer, String issuer) {
        return Jwts.builder().issuer(issuer).id(jti).issuedAt(new Date())
                .expiration(Date.from(expires)).claim("userid", 7L).claim("email", "pat@example.test")
                .claim("authorities", role).claim("airlineId", airlineId).signWith(signer).compact();
    }

    private String token(String role, Long airlineId) {
        return token(UUID.randomUUID().toString(), role, airlineId, Instant.now().plusSeconds(3600), key, "airline-user-service");
    }

    private MockServerWebExchange send(MockServerHttpRequest.BaseBuilder<?> request) {
        var exchange = MockServerWebExchange.from(request);
        filter.filter(exchange, downstream -> {
            forwarded.set(downstream);
            return Mono.empty();
        }).block();
        return exchange;
    }

    private MockServerWebExchange send(HttpMethod method, String path, String bearer) {
        var request = MockServerHttpRequest.method(method, path);
        if (bearer != null) request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        return send(request);
    }

    private void assertRejected(MockServerWebExchange exchange, HttpStatus status) {
        assertEquals(status, exchange.getResponse().getStatusCode());
        assertNull(forwarded.get(), "a rejected request must not reach a service");
    }

    @Test
    void publicRoutesPassWithoutTokenButLoseSpoofedIdentityHeaders() {
        send(MockServerHttpRequest.post("/auth/login").header("X-User-Id", "1").header("X-Airline-Id", "9"));
        var headers = forwarded.get().getRequest().getHeaders();
        assertNull(headers.getFirst("X-User-Id"));
        assertNull(headers.getFirst("X-Airline-Id"));

        forwarded.set(null);
        send(MockServerHttpRequest.get("/api/flight-instances/search?origin=SFO&destination=JFK&date=2026-12-20"));
        assertNotNull(forwarded.get(), "flight search is public");
        verifyNoInteractions(redis);
    }

    @Test
    void requestsWithoutAValidTokenAreUnauthorized() {
        assertRejected(send(HttpMethod.GET, "/api/bookings", null), HttpStatus.UNAUTHORIZED);
        assertRejected(send(HttpMethod.GET, "/api/bookings", "not-a-jwt"), HttpStatus.UNAUTHORIZED);
        SecretKey otherKey = Keys.hmacShaKeyFor("another-secret-that-is-also-32-bytes-long".getBytes(StandardCharsets.UTF_8));
        String jti = UUID.randomUUID().toString();
        Instant later = Instant.now().plusSeconds(3600);
        assertRejected(send(HttpMethod.GET, "/api/bookings", token(jti, "ROLE_USER", null, later, otherKey, "airline-user-service")),
                HttpStatus.UNAUTHORIZED);
        assertRejected(send(HttpMethod.GET, "/api/bookings", token(jti, "ROLE_USER", null, later, key, "someone-else")),
                HttpStatus.UNAUTHORIZED);
        assertRejected(send(HttpMethod.GET, "/api/bookings",
                token(jti, "ROLE_USER", null, Instant.now().minusSeconds(5), key, "airline-user-service")), HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(redis);
    }

    @Test
    void revokedTokenIsUnauthorized() {
        String jti = UUID.randomUUID().toString();
        when(redis.hasKey("auth:revoked:" + jti)).thenReturn(Mono.just(true));
        String revoked = token(jti, "ROLE_USER", null, Instant.now().plusSeconds(3600), key, "airline-user-service");
        assertRejected(send(HttpMethod.GET, "/api/bookings", revoked), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void redisOutageFailsClosed() {
        when(redis.hasKey(anyString())).thenReturn(Mono.error(new RedisConnectionFailureException("redis is down")));
        assertRejected(send(HttpMethod.GET, "/api/bookings", token("ROLE_USER", null)), HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void logoutRevokesTheTokenForItsRemainingLifetime() {
        String jti = UUID.randomUUID().toString();
        when(values.set(eq("auth:revoked:" + jti), eq("1"), any(Duration.class))).thenReturn(Mono.just(true));
        String session = token(jti, "ROLE_USER", null, Instant.now().plusSeconds(1800), key, "airline-user-service");

        var exchange = send(HttpMethod.POST, "/auth/logout", session);

        assertEquals(HttpStatus.NO_CONTENT, exchange.getResponse().getStatusCode());
        assertNull(forwarded.get(), "the gateway answers logout itself");
        var ttl = org.mockito.ArgumentCaptor.forClass(Duration.class);
        verify(values).set(eq("auth:revoked:" + jti), eq("1"), ttl.capture());
        assertTrue(ttl.getValue().compareTo(Duration.ofSeconds(1790)) > 0 && ttl.getValue().compareTo(Duration.ofSeconds(1800)) <= 0,
                "the revocation lives exactly as long as the token: " + ttl.getValue());
    }

    @Test
    void identityHeadersComeFromTheTokenNotTheClient() {
        send(MockServerHttpRequest.get("/api/bookings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token("ROLE_USER", null))
                .header("X-User-Id", "999"));
        var headers = forwarded.get().getRequest().getHeaders();
        assertEquals("7", headers.getFirst("X-User-Id"));
        assertEquals("pat@example.test", headers.getFirst("X-User-Email"));
        assertNull(headers.getFirst("X-Airline-Id"));
    }

    @Test
    void passengersReachOnlyTheirBookingAndPaymentRoutes() {
        String passenger = token("ROLE_USER", null);
        for (String path : new String[]{"/api/bookings", BOOKING, BOOKING + "/ticket"}) {
            forwarded.set(null);
            send(HttpMethod.GET, path, passenger);
            assertNotNull(forwarded.get(), path);
        }
        forwarded.set(null);
        send(HttpMethod.POST, BOOKING + "/cancel", passenger);
        assertNotNull(forwarded.get());

        forwarded.set(null);
        assertRejected(send(HttpMethod.GET, "/api/fleet", passenger), HttpStatus.FORBIDDEN);
        assertRejected(send(HttpMethod.POST, "/api/airlines/3/approve", passenger), HttpStatus.FORBIDDEN);
        assertRejected(send(HttpMethod.GET, "/api/users/all", passenger), HttpStatus.FORBIDDEN);
    }

    @Test
    void airlineOwnersNeedAnAirlineAndGetItAsATrustedHeader() {
        assertRejected(send(HttpMethod.GET, "/api/fleet", token("ROLE_AIRLINE_OWNER", null)), HttpStatus.FORBIDDEN);
        assertRejected(send(HttpMethod.GET, "/api/bookings", token("ROLE_AIRLINE_OWNER", 5L)), HttpStatus.FORBIDDEN);

        send(MockServerHttpRequest.method(HttpMethod.PATCH, "/api/flight-instances/12/fare")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("ROLE_AIRLINE_OWNER", 5L)).header("X-Airline-Id", "6"));
        var headers = forwarded.get().getRequest().getHeaders();
        assertEquals("5", headers.getFirst("X-Airline-Id"));
        assertEquals("5", headers.getFirst("Airline-Id"));
    }

    @Test
    void onlyPlatformAdminsModerateAirlines() {
        assertRejected(send(HttpMethod.POST, "/api/airlines/3/ban", token("ROLE_AIRLINE_OWNER", 3L)), HttpStatus.FORBIDDEN);
        send(HttpMethod.POST, "/api/airlines/3/ban", token("ROLE_ADMIN", null));
        assertNotNull(forwarded.get());
    }
}
