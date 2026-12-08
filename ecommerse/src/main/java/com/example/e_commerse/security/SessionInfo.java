package com.example.e_commerse.security;

import com.example.e_commerse.entity.Role;

/** What we know about a logged-in user, read back from the Redis session. */
public record SessionInfo(String username, Role role) {
}
