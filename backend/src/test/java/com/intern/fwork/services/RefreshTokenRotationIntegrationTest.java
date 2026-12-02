package com.intern.fwork.services;

import com.intern.fwork.entities.RefreshToken;
import com.intern.fwork.entities.User;
import com.intern.fwork.enums.Role;
import com.intern.fwork.repositories.RefreshTokenRepository;
import com.intern.fwork.repositories.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class RefreshTokenRotationIntegrationTest {
    @Autowired private UserRepository users;
    @Autowired private RefreshTokenRepository tokens;
    @Autowired private RefreshTokenService service;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String testUrl = System.getenv("FWORK_TEST_POSTGRES_URL");
        if (testUrl != null) {
            properties.add("spring.datasource.url", () -> testUrl);
            properties.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
            properties.add("spring.datasource.username", () -> System.getenv("FWORK_TEST_POSTGRES_USER"));
            properties.add("spring.datasource.password", () -> System.getenv("FWORK_TEST_POSTGRES_PASSWORD"));
            properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
            properties.add("spring.jpa.hibernate.ddl-auto", () -> "update");
        }
    }

    @Test
    void rotationAndRevocationPersistAcrossTransactions() {
        User user = newUser();
        var original = service.create(user);
        var parallelSession = service.create(user);
        var successor = service.rotate(original.token());
        assertNotEquals(original.token(), successor.token());
        assertTrue(tokens.findByToken(successor.token()).isEmpty());
        assertTrue(tokens.findById(original.id()).orElseThrow().isRevoked());
        assertFalse(tokens.findById(successor.id()).orElseThrow().isRevoked());

        assertThrows(AccessDeniedException.class, () -> service.rotate(original.token()));
        assertTrue(tokens.findById(successor.id()).orElseThrow().isRevoked());
        assertTrue(tokens.findById(parallelSession.id()).orElseThrow().isRevoked());
    }

    @Test
    void expirationAndLogoutPreventFurtherRotation() {
        User user = newUser();
        var expired = service.create(user);
        RefreshToken stored = tokens.findById(expired.id()).orElseThrow();
        stored.setExpiryDate(Instant.now().minusSeconds(1));
        tokens.saveAndFlush(stored);
        assertThrows(AccessDeniedException.class, () -> service.rotate(expired.token()));
        assertFalse(tokens.findById(expired.id()).orElseThrow().isRevoked());

        var loggedOut = service.create(user);
        service.revoke(loggedOut.token());
        assertThrows(AccessDeniedException.class, () -> service.rotate(loggedOut.token()));
        assertTrue(tokens.findById(loggedOut.id()).orElseThrow().isRevoked());
    }

    @Test
    void concurrentRefreshHasExactlyOneSuccessor() throws Exception {
        User user = newUser();
        String token = service.create(user).token();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Long> attempt = () -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                try {
                    service.rotate(token);
                    return 1L;
                } catch (AccessDeniedException expected) {
                    return 0L;
                }
            };
            var first = executor.submit(attempt);
            var second = executor.submit(attempt);
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(1L, first.get(20, TimeUnit.SECONDS) + second.get(20, TimeUnit.SECONDS));
        }
        var sessions = tokens.findAllByUser(user);
        assertEquals(2, sessions.size());
        assertTrue(sessions.stream().allMatch(RefreshToken::isRevoked));
    }

    private User newUser() {
        return users.saveAndFlush(User.builder().name("Rotation Test")
                .email(UUID.randomUUID() + "@example.invalid").passwordHash("test fixture")
                .role(Role.USER).build());
    }
}
