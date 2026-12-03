package com.tatkal.booking.common.config;

import com.tatkal.booking.user.entity.Role;
import com.tatkal.booking.user.entity.User;
import com.tatkal.booking.user.repository.UserRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Refuses to start when a seeded/default administrator account still uses the
 * well-known {@code admin123} password.
 */
@Component
public class DefaultAdminCredentialStartupCheck implements ApplicationRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public DefaultAdminCredentialStartupCheck(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (User user : userRepository.findAll()) {
            if (user.getRole() == Role.ADMIN
                    && passwordEncoder.matches("admin123", user.getPassword())) {
                throw new IllegalStateException(
                        "Startup blocked: administrator account '" + user.getEmail()
                                + "' still uses the default password. Change it before starting.");
            }
        }
    }
}