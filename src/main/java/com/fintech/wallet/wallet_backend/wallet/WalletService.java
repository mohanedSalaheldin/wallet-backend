package com.fintech.wallet.wallet_backend.wallet;

import com.fintech.wallet.wallet_backend.exception.BusinessException;
import com.fintech.wallet.wallet_backend.ledger.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WalletService {

    private static final int MONEY_SCALE = 4;

    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    @Transactional(readOnly = true)
    public WalletResponse getMyWallet(Long userId) {
        Wallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new BusinessException("Wallet not found", HttpStatus.NOT_FOUND));
        return toWalletResponse(wallet);
    }

    @Transactional
    public TransactionResponse deposit(Long userId, String idempotencyKey, DepositRequest request) {
        validateIdempotencyKey(idempotencyKey);

        BigDecimal amount = normalizeAmount(request.getAmount());
        String requestHash = hashRequest(TransactionType.DEPOSIT, userId, amount, null);

        Transaction existing = transactionRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (existing != null) {
            return replayIdempotentResult(existing, requestHash);
        }

        Wallet wallet = walletRepository.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException("Wallet not found", HttpStatus.NOT_FOUND));

        ensureWalletActive(wallet);

        Transaction tx = transactionRepository.save(Transaction.builder()
                .referenceCode(generateReferenceCode("DEP"))
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .type(TransactionType.DEPOSIT)
                .status(TransactionStatus.COMPLETED)
                .amount(amount)
                .currency(wallet.getCurrency())
                .description(request.getDescription() != null ? request.getDescription() : "Wallet deposit")
                .build());

        BigDecimal newBalance = wallet.getBalance().add(amount).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        wallet.setBalance(newBalance);
        walletRepository.save(wallet);

        ledgerEntryRepository.save(LedgerEntry.builder()
                .transaction(tx)
                .wallet(wallet)
                .direction(EntryDirection.CREDIT)
                .amount(amount)
                .balanceAfter(newBalance)
                .build());

        return toTransactionResponse(tx);
    }

    @Transactional
    public TransactionResponse transfer(Long senderUserId, String idempotencyKey, TransferRequest request) {
        validateIdempotencyKey(idempotencyKey);

        BigDecimal amount = normalizeAmount(request.getAmount());
        String receiverAccountNumber = normalizeAccountNumber(request.getTargetAccountNumber());
        String requestHash = hashRequest(TransactionType.P2P_TRANSFER, senderUserId, amount, receiverAccountNumber);

        Transaction existing = transactionRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (existing != null) {
            return replayIdempotentResult(existing, requestHash);
        }

        String senderAccountNumber = walletRepository.findAccountNumberByUserId(senderUserId)
                .orElseThrow(() -> new BusinessException("Sender wallet not found", HttpStatus.NOT_FOUND));

        if (!walletRepository.existsByAccountNumber(receiverAccountNumber)) {
            throw new BusinessException("Recipient wallet not found", HttpStatus.NOT_FOUND);
        }

        if (senderAccountNumber.equals(receiverAccountNumber)) {
            throw new BusinessException("Cannot transfer to the same wallet", HttpStatus.BAD_REQUEST);
        }

        String firstAcc = senderAccountNumber.compareTo(receiverAccountNumber) <= 0
                ? senderAccountNumber
                : receiverAccountNumber;
        String secondAcc = firstAcc.equals(senderAccountNumber)
                ? receiverAccountNumber
                : senderAccountNumber;

        Wallet firstLocked = walletRepository.findByAccountNumberForUpdate(firstAcc)
                .orElseThrow(() -> new BusinessException("Wallet not found", HttpStatus.NOT_FOUND));
        Wallet secondLocked = walletRepository.findByAccountNumberForUpdate(secondAcc)
                .orElseThrow(() -> new BusinessException("Wallet not found", HttpStatus.NOT_FOUND));

        // The database collation may match account numbers that differ as Java strings,
        // so make sure these really are two different wallets.
        if (firstLocked.getId().equals(secondLocked.getId())) {
            throw new BusinessException("Cannot transfer to the same wallet", HttpStatus.BAD_REQUEST);
        }

        Wallet lockedSender = firstLocked.getAccountNumber().equals(senderAccountNumber)
                ? firstLocked
                : secondLocked;
        Wallet lockedReceiver = lockedSender == firstLocked ? secondLocked : firstLocked;

        ensureWalletActive(lockedSender);
        ensureWalletActive(lockedReceiver);

        if (!lockedSender.getCurrency().equals(lockedReceiver.getCurrency())) {
            throw new BusinessException("Currency mismatch between wallets", HttpStatus.BAD_REQUEST);
        }

        if (lockedSender.getBalance().compareTo(amount) < 0) {
            throw new BusinessException("Insufficient balance", HttpStatus.BAD_REQUEST);
        }

        Transaction tx = transactionRepository.save(Transaction.builder()
                .referenceCode(generateReferenceCode("TXN"))
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .type(TransactionType.P2P_TRANSFER)
                .status(TransactionStatus.COMPLETED)
                .amount(amount)
                .currency(lockedSender.getCurrency())
                .description(request.getDescription() != null ? request.getDescription() : "P2P transfer")
                .build());

        BigDecimal senderNewBalance = lockedSender.getBalance().subtract(amount).setScale(MONEY_SCALE,
                RoundingMode.HALF_UP);
        BigDecimal receiverNewBalance = lockedReceiver.getBalance().add(amount).setScale(MONEY_SCALE,
                RoundingMode.HALF_UP);

        lockedSender.setBalance(senderNewBalance);
        lockedReceiver.setBalance(receiverNewBalance);
        walletRepository.save(lockedSender);
        walletRepository.save(lockedReceiver);

        ledgerEntryRepository.save(LedgerEntry.builder()
                .transaction(tx)
                .wallet(lockedSender)
                .direction(EntryDirection.DEBIT)
                .amount(amount)
                .balanceAfter(senderNewBalance)
                .build());

        ledgerEntryRepository.save(LedgerEntry.builder()
                .transaction(tx)
                .wallet(lockedReceiver)
                .direction(EntryDirection.CREDIT)
                .amount(amount)
                .balanceAfter(receiverNewBalance)
                .build());

        return toTransactionResponse(tx);
    }

    /**
     * Lets the sender confirm who owns an account before transferring to it.
     */
    @Transactional(readOnly = true)
    public RecipientResponse getRecipient(Long senderUserId, String accountNumber) {
        Wallet wallet = walletRepository.findByAccountNumber(normalizeAccountNumber(accountNumber))
                .orElseThrow(() -> new BusinessException("Recipient wallet not found", HttpStatus.NOT_FOUND));

        if (wallet.getUser().getId().equals(senderUserId)) {
            throw new BusinessException("Cannot transfer to the same wallet", HttpStatus.BAD_REQUEST);
        }
        ensureWalletActive(wallet);

        return RecipientResponse.builder()
                .accountNumber(wallet.getAccountNumber())
                .fullName(wallet.getUser().getFullName())
                .build();
    }

    @Transactional(readOnly = true)
    public List<LedgerEntryResponse> getMyLedger(Long userId) {
        Wallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new BusinessException("Wallet not found", HttpStatus.NOT_FOUND));

        return ledgerEntryRepository.findByWalletIdOrderByIdDesc(wallet.getId())
                .stream()
                .map(entry -> LedgerEntryResponse.builder()
                        .id(entry.getId())
                        .referenceCode(entry.getTransaction().getReferenceCode())
                        .type(entry.getTransaction().getType())
                        .direction(entry.getDirection())
                        .amount(entry.getAmount())
                        .balanceAfter(entry.getBalanceAfter())
                        .currency(entry.getTransaction().getCurrency())
                        .createdAt(entry.getCreatedAt())
                        .build())
                .toList();
    }

    private void validateIdempotencyKey(String key) {
        if (key == null || key.isBlank()) {
            throw new BusinessException("Idempotency-Key header is required", HttpStatus.BAD_REQUEST);
        }
    }

    private TransactionResponse replayIdempotentResult(Transaction existing, String requestHash) {
        if (!requestHash.equals(existing.getRequestHash())) {
            throw new BusinessException("Idempotency key reused with different request payload",
                    HttpStatus.CONFLICT);
        }
        return toTransactionResponse(existing);
    }

    private String hashRequest(TransactionType type, Long userId, BigDecimal amount, String targetAccountNumber) {
        String payload = String.join("|",
                type.name(),
                String.valueOf(userId),
                amount.toPlainString(),
                targetAccountNumber == null ? "" : targetAccountNumber);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm is not available", e);
        }
    }

    private String normalizeAccountNumber(String accountNumber) {
        return accountNumber.trim().toUpperCase(Locale.ROOT);
    }

    private BigDecimal normalizeAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Amount must be greater than zero", HttpStatus.BAD_REQUEST);
        }
        return amount.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    private void ensureWalletActive(Wallet wallet) {
        if (wallet.getStatus() != WalletStatus.ACTIVE) {
            throw new BusinessException("Wallet is not active", HttpStatus.CONFLICT);
        }
    }

    private String generateReferenceCode(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private WalletResponse toWalletResponse(Wallet wallet) {
        return WalletResponse.builder()
                .accountNumber(wallet.getAccountNumber())
                .balance(wallet.getBalance())
                .currency(wallet.getCurrency())
                .status(wallet.getStatus().name())
                .build();
    }

    private TransactionResponse toTransactionResponse(Transaction tx) {
        return TransactionResponse.builder()
                .referenceCode(tx.getReferenceCode())
                .type(tx.getType())
                .status(tx.getStatus())
                .amount(tx.getAmount())
                .currency(tx.getCurrency())
                .description(tx.getDescription())
                .createdAt(tx.getCreatedAt())
                .build();
    }
}
