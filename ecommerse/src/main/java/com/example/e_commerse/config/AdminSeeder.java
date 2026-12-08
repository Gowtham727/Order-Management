package com.example.e_commerse.config;

import com.example.e_commerse.entity.Role;
import com.example.e_commerse.entity.User;
import com.example.e_commerse.repository.LoginRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the first ADMIN account at startup. Public registration can only create USER accounts,
 * so this is the only way to get an admin. Does nothing unless both properties are set:
 *   app.admin.username / app.admin.password   (env: APP_ADMIN_USERNAME / APP_ADMIN_PASSWORD)
 */
@Component
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final LoginRepo loginRepo;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String password;

    public AdminSeeder(LoginRepo loginRepo,
                       PasswordEncoder passwordEncoder,
                       @Value("${app.admin.username:}") String username,
                       @Value("${app.admin.password:}") String password) {
        this.loginRepo = loginRepo;
        this.passwordEncoder = passwordEncoder;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            return;
        }
        if (loginRepo.existsByUsername(username)) {
            return;
        }
        loginRepo.save(new User(null, username, passwordEncoder.encode(password), Role.ADMIN));
        log.info("Created admin user '{}'", username);
    }
}
