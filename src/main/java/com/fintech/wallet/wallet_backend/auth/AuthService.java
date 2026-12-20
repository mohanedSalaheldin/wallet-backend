package com.fintech.wallet.wallet_backend.auth;

import com.fintech.wallet.wallet_backend.exception.BusinessException;
import com.fintech.wallet.wallet_backend.security.JwtService;
import com.fintech.wallet.wallet_backend.user.User;
import com.fintech.wallet.wallet_backend.user.UserRepository;
import com.fintech.wallet.wallet_backend.wallet.Wallet;
import com.fintech.wallet.wallet_backend.wallet.WalletRepository;
import com.fintech.wallet.wallet_backend.wallet.WalletStatus;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = request.getEmail().trim().toLowerCase();

        if (userRepository.existsByEmail(email)) {
            throw new BusinessException("Email is already registered", HttpStatus.CONFLICT);
        }
        if (userRepository.existsByPhoneNumber(request.getPhoneNumber().trim())) {
            throw new BusinessException("Phone number is already registered", HttpStatus.CONFLICT);
        }

        User user = User.builder()
                .fullName(request.getFullName().trim())
                .email(email)
                .phoneNumber(request.getPhoneNumber().trim())
                .passwordHash(passwordEncoder.encode(request.getPassword().trim()))
                .active(true)
                .build();

        User savedUser = userRepository.save(user);

        Wallet wallet = Wallet.builder()
                .user(savedUser)
                .accountNumber(generateUniqueAccountNumber())
                .balance(BigDecimal.ZERO)
                .currency(Wallet.DEFAULT_CURRENCY)
                .status(WalletStatus.ACTIVE)
                .build();

        Wallet savedWallet = walletRepository.save(wallet);

        String token = jwtService.generateToken(savedUser);

        return AuthResponse.builder()
                .token(token)
                .email(savedUser.getEmail())
                .fullName(savedUser.getFullName())
                .accountNumber(savedWallet.getAccountNumber())
                .build();

    }

    public AuthResponse login(LoginRequest request) {
        String identifier = normalizeIdentifier(request.getIdentifier());

        // Password is trimmed the same way it was trimmed (then hashed) at registration.
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        identifier,
                        request.getPassword().trim()));

        User user = userRepository.findByEmailOrPhoneNumber(identifier)
                .orElseThrow(() -> new BusinessException("Invalid credentials", HttpStatus.UNAUTHORIZED));

        Wallet wallet = walletRepository.findByUserId(user.getId())
                .orElseThrow(() -> new BusinessException("Wallet not found for user", HttpStatus.NOT_FOUND));

        String token = jwtService.generateToken(user);
        return AuthResponse.builder()
                .token(token)
                .email(user.getEmail())
                .fullName(user.getFullName())
                .accountNumber(wallet.getAccountNumber())
                .build();

    }

    /**
     * Emails are stored lower-cased, so an email identifier is lower-cased too;
     * phone numbers are only trimmed.
     */
    private String normalizeIdentifier(String identifier) {
        String trimmed = identifier.trim();
        return trimmed.contains("@") ? trimmed.toLowerCase() : trimmed;
    }

    private String generateUniqueAccountNumber() {
        String accountNumber;
        do {
            long number = 1_000_000_000L + (Math.abs(RANDOM.nextLong()) % 9_000_000_000L);
            accountNumber = "WAL-" + number;
        } while (walletRepository.existsByAccountNumber(accountNumber));
        return accountNumber;
    }

}
