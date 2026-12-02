package com.intern.fwork.services.impl;

import com.intern.fwork.entities.RefreshToken;
import com.intern.fwork.entities.User;
import com.intern.fwork.exceptions.ResourceNotFoundException;
import com.intern.fwork.repositories.RefreshTokenRepository;
import com.intern.fwork.repositories.UserRepository;
import com.intern.fwork.services.RefreshTokenService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;

    @Value("${jwt.refresh-expiration}")
    private long refreshExpiration;

    @Override
    public IssuedToken create(User user) {
        String rawToken = UUID.randomUUID().toString();
        UUID familyId = UUID.randomUUID();
        RefreshToken refreshToken =
                RefreshToken.builder()
                        .token(digest(rawToken))
                        .user(user)
                        .familyId(familyId)
                        .expiryDate(
                                Instant.now().plusMillis(refreshExpiration)
                        )
                        .revoked(false)
                        .build();

        return new IssuedToken(refreshTokenRepository.save(refreshToken).getId(), user, rawToken);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = AccessDeniedException.class)
    public IssuedToken rotate(String token) {
        String hashedToken = digest(token);
        User user = lockSessionOwner(hashedToken);
        RefreshToken oldToken = refreshTokenRepository.findByToken(hashedToken)
                .orElseThrow(() -> new ResourceNotFoundException("Refresh token not found"));

        // REPLAY / REUSE DETECTION:
        // If an already revoked token is submitted, assume compromise and revoke all sessions for this user.
        if (oldToken.isRevoked()) {
            revokeAll(user);
            throw new AccessDeniedException(
                    "Refresh token reuse detected. All user sessions have been revoked."
            );
        }

        if (oldToken.getExpiryDate().isBefore(Instant.now())) {
            throw new AccessDeniedException("Refresh token expired");
        }

        // Atomically revoke the consumed token
        oldToken.setRevoked(true);

        UUID familyId = oldToken.getFamilyId() != null ? oldToken.getFamilyId() : UUID.randomUUID();
        oldToken.setFamilyId(familyId);

        String newTokenString = UUID.randomUUID().toString();
        String successorDigest = digest(newTokenString);
        oldToken.setReplacedBy(successorDigest);
        refreshTokenRepository.save(oldToken);

        RefreshToken newToken = RefreshToken.builder()
                .token(successorDigest)
                .user(user)
                .familyId(familyId)
                .expiryDate(Instant.now().plusMillis(refreshExpiration))
                .revoked(false)
                .build();

        return new IssuedToken(refreshTokenRepository.save(newToken).getId(), user, newTokenString);
    }

    @Override
    public RefreshToken verify(String token) {

        RefreshToken refreshToken =
                refreshTokenRepository.findByToken(digest(token))
                        .orElseThrow(() ->
                                new ResourceNotFoundException("Refresh token not found"));

        if (refreshToken.isRevoked()) {
            throw new AccessDeniedException("Refresh token revoked");
        }

        if (refreshToken.getExpiryDate().isBefore(Instant.now())) {
            throw new AccessDeniedException("Refresh token expired");
        }

        return refreshToken;
    }


    @Override
    public void revoke(String token) {
        lockSessionOwner(digest(token));

        RefreshToken refreshToken =
                refreshTokenRepository.findByToken(digest(token))
                        .orElseThrow(() ->
                                new ResourceNotFoundException("Token not found"));

        refreshToken.setRevoked(true);

        refreshTokenRepository.save(refreshToken);
    }

    private User lockSessionOwner(String hashedToken) {
        UUID ownerId = refreshTokenRepository.findOwnerId(hashedToken)
                .orElseThrow(() -> new ResourceNotFoundException("Refresh token not found"));
        // Serialize updates across all refresh tokens for the same account.
        return userRepository.findForSessionUpdate(ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Refresh token owner not found"));
    }

    private String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    @Override
    public void revokeAll(User user) {
        List<RefreshToken> tokens = refreshTokenRepository.findAllByUser(user);
        for (RefreshToken token : tokens) {
            if (!token.isRevoked()) {
                token.setRevoked(true);
            }
        }
        refreshTokenRepository.saveAll(tokens);
    }
}
