package com.lendbridge.config;

import com.lendbridge.auth.PasswordPolicy;
import com.lendbridge.role.Role;
import com.lendbridge.role.RoleName;
import com.lendbridge.role.RoleRepository;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
import com.lendbridge.user.UserStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Creates the very first administrator from environment variables when no admin exists yet.
 * Roles and default settings are seeded by Flyway (V3). Idempotent.
 */
@Component
public class DataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties properties;

    public DataInitializer(RoleRepository roleRepository, UserRepository userRepository,
                           PasswordEncoder passwordEncoder, AppProperties properties) {
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<User> admins = userRepository.findByRoleName(RoleName.ADMIN);
        if (!admins.isEmpty()) {
            return;
        }
        String email = properties.getBootstrap().getAdminEmail();
        String password = properties.getBootstrap().getAdminPassword();
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            log.warn("No administrator exists and BOOTSTRAP_ADMIN_EMAIL / BOOTSTRAP_ADMIN_PASSWORD are not configured. "
                    + "Set them to bootstrap the first ADMIN account.");
            return;
        }
        if (!PasswordPolicy.isValid(password)) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD does not satisfy the password policy: "
                    + String.join("; ", PasswordPolicy.violations(password)));
        }
        Role adminRole = roleRepository.findByName(RoleName.ADMIN)
                .orElseThrow(() -> new IllegalStateException("ADMIN role is missing - check Flyway migrations"));
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.warn("Cannot bootstrap admin: a non-admin user already uses email {}", normalizedEmail);
            return;
        }
        User admin = new User(normalizedEmail, passwordEncoder.encode(password),
                properties.getBootstrap().getAdminName(), null, UserStatus.ACTIVE, adminRole);
        userRepository.save(admin);
        log.info("Bootstrapped initial administrator account {}", normalizedEmail);
    }
}
