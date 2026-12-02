package com.intern.fwork.repositories;

import com.intern.fwork.entities.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findForSessionUpdate(@Param("id") UUID id);

    //SELECT * FROM users WHERE email = ?
    Optional<User> findByEmail(String mail);

    Optional<User> findByGoogleSub(String googleSub);

    //dùng cho đăng kí
    //SELECT EXISTS (
    //    SELECT *
    //    FROM users
    //    WHERE email = ?
    //);
    boolean existsByEmail(String email);

    java.util.List<User> findByEmailContainingIgnoreCaseOrNameContainingIgnoreCase(String email, String name);
}
