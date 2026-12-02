package com.intern.fwork.services;

import com.intern.fwork.entities.RefreshToken;
import com.intern.fwork.entities.User;

import java.util.UUID;

public interface RefreshTokenService {

    record IssuedToken(UUID id, User user, String token) {}

    IssuedToken create(User user);

    RefreshToken verify(String token);

    IssuedToken rotate(String token);

    void revoke(String token);

    void revokeAll(User user);
}
