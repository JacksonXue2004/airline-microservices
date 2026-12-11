package com.yu.service.Impl;

import com.yu.config.JwtProvider;
import com.yu.enums.UserRole;
import com.yu.model.User;
import com.yu.payload.dto.UserDTO;
import com.yu.repository.UserRepository;
import com.yu.service.CustomUserDetailsService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Sign-up and login answers, and the token contract the gateway relies on. */
class AuthServiceImplTest {
    private static final String SECRET = "user-service-test-secret-with-32-bytes";
    private final UserRepository users = mock(UserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final AuthServiceImpl auth = new AuthServiceImpl(users, encoder, new JwtProvider(SECRET),
            new CustomUserDetailsService(users));

    private User passenger(String email, String password) {
        return User.builder().id(7L).email(email).password(encoder.encode(password)).role(UserRole.ROLE_USER)
                .fullName("Pat").build();
    }

    private static UserDTO signup(String email, UserRole role) {
        return UserDTO.builder().email(email).password("correct horse").fullName("Pat").role(role).build();
    }

    private Claims parse(String jwt) {
        return Jwts.parser().verifyWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .requireIssuer("airline-user-service").build().parseSignedClaims(jwt).getPayload();
    }

    @Test
    void loginIssuesATokenTheGatewayAccepts() throws Exception {
        when(users.findByEmail("pat@example.test")).thenReturn(passenger("pat@example.test", "correct horse"));

        Claims claims = parse(auth.login("pat@example.test", "correct horse").getJwt());

        assertNotNull(claims.getId(), "the gateway revokes tokens by jti");
        Duration lifetime = Duration.between(Instant.now(), claims.getExpiration().toInstant());
        assertTrue(lifetime.compareTo(Duration.ofHours(23)) > 0 && lifetime.compareTo(Duration.ofHours(24)) <= 0);
        assertEquals(7L, claims.get("userid", Long.class));
        assertEquals("pat@example.test", claims.get("email", String.class));
        assertEquals("ROLE_USER", claims.get("authorities", String.class));
    }

    @Test
    void aWrongPasswordAndAnUnknownEmailGetTheSameAnswer() {
        when(users.findByEmail("pat@example.test")).thenReturn(passenger("pat@example.test", "correct horse"));

        var wrongPassword = assertThrows(ResponseStatusException.class, () -> auth.login("pat@example.test", "guess"));
        var unknownEmail = assertThrows(ResponseStatusException.class, () -> auth.login("nobody@example.test", "guess"));

        assertEquals(401, wrongPassword.getStatusCode().value());
        assertEquals(401, unknownEmail.getStatusCode().value());
        assertEquals(wrongPassword.getReason(), unknownEmail.getReason());
    }

    @Test
    void signingUpWithATakenEmailIsAConflict() {
        when(users.findByEmail("pat@example.test")).thenReturn(passenger("pat@example.test", "correct horse"));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> auth.signup(signup("pat@example.test", null))).getStatusCode().value());

        when(users.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("Duplicate entry for key 'email'"));
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> auth.signup(signup("sam@example.test", null))).getStatusCode().value(),
                "two signups racing for one email: the unique key decides");
    }

    @Test
    void publicSignupOnlyCreatesPassengers() {
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> auth.signup(signup("owner@example.test", UserRole.ROLE_AIRLINE_OWNER))).getStatusCode().value());
        verify(users, never()).saveAndFlush(any());
    }
}
