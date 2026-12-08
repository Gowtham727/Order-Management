package com.example.e_commerse.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "users")
@Data
@AllArgsConstructor
@NoArgsConstructor
public class User {
    @Id
    private String id;

    // Unique index closes the race where two registrations with the same username arrive together.
    // (Index is created because spring.data.mongodb.auto-index-creation=true.)
    @Indexed(unique = true)
    private String username;

    // Stored as a BCrypt hash. Old plain-text accounts are upgraded on their next login.
    private String password;

    // Never taken from the client: LoginService.register always sets USER.
    private Role role = Role.USER;
}
