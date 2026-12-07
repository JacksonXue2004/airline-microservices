package com.yu.gateway;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.*;
import reactor.core.publisher.Mono;

/** Only explicitly supported portal operations are exposed on the public listener. */
@Component
public class AccessFilter implements WebFilter, Ordered {
    private final JwtParser tokens;
    private final ReactiveStringRedisTemplate redis;

    public AccessFilter(@Value("${JWT_SECRET}") String secret, ReactiveStringRedisTemplate redis) {
        this.tokens = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .requireIssuer("airline-user-service").build();
        this.redis = redis;
    }

    public int getOrder() { return -100; }

    private Mono<Void> status(ServerWebExchange exchange, HttpStatus status) {
        exchange.getResponse().setStatusCode(status);
        return exchange.getResponse().setComplete();
    }

    public Mono<Void> filter(ServerWebExchange original, WebFilterChain chain) {
        var request = original.getRequest().mutate().headers(h -> {
            for (String key : new String[]{"X-User-Id","X-User-Email","X-Airline-Id","Airline-Id","X-Role"})
                h.remove(key);
        }).build();
        var exchange = original.mutate().request(request).build();
        String path = request.getURI().getRawPath();
        String method = request.getMethod().name();
        boolean post = method.equals("POST"), get = method.equals("GET");
        if ((post && (path.equals("/auth/login") || path.equals("/auth/signup") || path.equals("/api/payments/razorpay/webhook")))
                || (get && path.equals("/api/flight-instances/search"))) return chain.filter(exchange);

        String bearer = request.getHeaders().getFirst("Authorization");
        if (bearer == null || !bearer.startsWith("Bearer ")) return status(exchange,HttpStatus.UNAUTHORIZED);
        Claims claims;
        try {
            claims = tokens.parseSignedClaims(bearer.substring(7)).getPayload();
        } catch (JwtException | IllegalArgumentException invalid) {
            return status(exchange,HttpStatus.UNAUTHORIZED);
        }
        if (claims.getId() == null || claims.getExpiration() == null) return status(exchange,HttpStatus.UNAUTHORIZED);
        String key = "auth:revoked:" + claims.getId();
        return redis.hasKey(key).flatMap(revoked -> {
            if (revoked) return status(exchange,HttpStatus.UNAUTHORIZED);
            if (post && path.equals("/auth/logout")) {
                Duration ttl = Duration.between(Instant.now(),claims.getExpiration().toInstant());
                if (ttl.isNegative() || ttl.isZero()) return status(exchange,HttpStatus.UNAUTHORIZED);
                return redis.opsForValue().set(key,"1",ttl)
                        .flatMap(ok -> status(exchange,ok ? HttpStatus.NO_CONTENT : HttpStatus.SERVICE_UNAVAILABLE));
            }
            String role = claims.get("authorities", String.class);
            boolean ownerAction = (get && path.equals("/api/flights/airline")) || ((get || post) && path.equals("/api/flight-instances"))
                    || ((get || post) && path.equals("/api/fleet"))
                    || (get && path.matches("/api/flight-instances/[0-9]+/inventory"))
                    || (method.equals("PATCH") && path.matches("/api/flight-instances/[0-9]+/fare"));
            boolean platformAction = post && path.matches("/api/airlines/[0-9]+/(approve|suspend|ban)");
            if (!(get && path.equals("/api/users/profile"))
                    && !("ROLE_USER".equals(role) && ((get || post) && path.equals("/api/bookings")
                    || post && path.matches("/api/bookings/[0-9a-f-]{36}/cancel")
                    || get && path.matches("/api/bookings/[0-9a-f-]{36}(/ticket)?")))
                    && !("ROLE_USER".equals(role) && (post && path.matches("/api/payments/[0-9a-f-]{36}(/checkout)?")
                    || get && path.equals("/api/payments/mode")))
                    && !(ownerAction && "ROLE_AIRLINE_OWNER".equals(role) && claims.get("airlineId") != null)
                    && !(platformAction && "ROLE_ADMIN".equals(role))) return status(exchange,HttpStatus.FORBIDDEN);
            var trusted = request.mutate().headers(h -> {
                h.set("X-User-Id",claims.get("userid").toString());
                h.set("X-User-Email",claims.get("email",String.class));
                if (ownerAction) {
                    String airline = claims.get("airlineId").toString();
                    h.set("Airline-Id",airline);
                    h.set("X-Airline-Id",airline);
                }
            }).build();
            return chain.filter(exchange.mutate().request(trusted).build());
        }).onErrorResume(DataAccessException.class, e -> status(exchange,HttpStatus.SERVICE_UNAVAILABLE));
    }
}
