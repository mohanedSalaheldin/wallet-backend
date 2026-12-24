package com.fintech.wallet.wallet_backend.config;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fintech.wallet.wallet_backend.auth.AuthResponse;
import com.fintech.wallet.wallet_backend.auth.AuthService;
import com.fintech.wallet.wallet_backend.auth.RegisterRequest;
import com.fintech.wallet.wallet_backend.user.UserRepository;
import com.fintech.wallet.wallet_backend.wallet.DepositRequest;
import com.fintech.wallet.wallet_backend.wallet.TransferRequest;
import com.fintech.wallet.wallet_backend.wallet.WalletService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Fills an empty database with two demo accounts and a little history, so a fresh
 * clone or a new deployment can be tried right away. Goes through the normal
 * services, so balances and ledger entries stay consistent.
 *
 * Runs at startup when app.seed.enabled is true and there are no users yet.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DemoDataSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final AuthService authService;
    private final WalletService walletService;

    @Value("${app.seed.enabled:true}")
    private boolean enabled;

    @Value("${app.seed.password:}")
    private String configuredPassword;

    @Override
    public void run(ApplicationArguments args) {
        if (enabled) {
            seedIfEmpty();
        }
    }

    /** All or nothing: a failure part-way must not leave users that block a retry. */
    @Transactional
    public boolean seedIfEmpty() {
        if (userRepository.count() > 0) {
            log.info("Demo data skipped: the database already has users");
            return false;
        }

        String password = configuredPassword.isBlank() ? randomPassword() : configuredPassword.trim();

        AuthResponse sara = register("Sara Ahmed", "sara@demo.wallet", "+249900000001", password);
        AuthResponse omar = register("Omar Ali", "omar@demo.wallet", "+249900000002", password);
        Long saraId = userRepository.findByEmailOrPhoneNumber(sara.getEmail()).orElseThrow().getId();

        DepositRequest deposit = new DepositRequest();
        deposit.setAmount(new BigDecimal("1000.00"));
        deposit.setDescription("Welcome deposit");
        walletService.deposit(saraId, UUID.randomUUID().toString(), deposit);

        TransferRequest transfer = new TransferRequest();
        transfer.setTargetAccountNumber(omar.getAccountNumber());
        transfer.setAmount(new BigDecimal("150.00"));
        transfer.setDescription("Lunch");
        walletService.transfer(saraId, UUID.randomUUID().toString(), transfer);

        log.info("Demo data added: {} ({}) and {} ({})",
                sara.getEmail(), sara.getAccountNumber(), omar.getEmail(), omar.getAccountNumber());
        if (configuredPassword.isBlank()) {
            log.warn("SEED_DEMO_PASSWORD is not set. Generated demo password: {}", password);
        }
        return true;
    }

    private AuthResponse register(String fullName, String email, String phone, String password) {
        RegisterRequest request = new RegisterRequest();
        request.setFullName(fullName);
        request.setEmail(email);
        request.setPhoneNumber(phone);
        request.setPassword(password);
        return authService.register(request);
    }

    private static String randomPassword() {
        byte[] bytes = new byte[12];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
