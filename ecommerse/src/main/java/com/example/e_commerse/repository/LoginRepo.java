package com.example.e_commerse.repository;

import com.example.e_commerse.entity.User;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface LoginRepo extends MongoRepository<User,String> {
    // Password is no longer part of the query: the hash is compared in LoginService.
    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);
}
