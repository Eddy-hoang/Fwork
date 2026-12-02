package com.intern.fwork.repositories;

import com.intern.fwork.entities.RefreshToken;
import com.intern.fwork.entities.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByToken(String token);

    @Query("select r.user.id from RefreshToken r where r.token = :token")
    Optional<UUID> findOwnerId(@Param("token") String token);

    List<RefreshToken> findAllByUser(User user);

}
