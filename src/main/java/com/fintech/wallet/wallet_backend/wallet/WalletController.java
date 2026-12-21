package com.fintech.wallet.wallet_backend.wallet;

import com.fintech.wallet.wallet_backend.common.ApiResponse;
import com.fintech.wallet.wallet_backend.user.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/wallets")
@RequiredArgsConstructor
public class WalletController {

    private final WalletService walletService;

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<WalletResponse>> getMyWallet(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(ApiResponse.ok("Wallet retrieved", walletService.getMyWallet(user.getId())));
    }

    @PostMapping("/deposit")
    public ResponseEntity<ApiResponse<TransactionResponse>> deposit(
            @AuthenticationPrincipal User user,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody DepositRequest request) {
        TransactionResponse res = walletService.deposit(user.getId(), idempotencyKey, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok("Deposit completed", res));
    }

    @PostMapping("/transfer")
    public ResponseEntity<ApiResponse<TransactionResponse>> transfer(
            @AuthenticationPrincipal User user,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        TransactionResponse res = walletService.transfer(user.getId(), idempotencyKey, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok("Transfer completed", res));
    }

    @GetMapping("/recipients/{accountNumber}")
    public ResponseEntity<ApiResponse<RecipientResponse>> getRecipient(
            @AuthenticationPrincipal User user,
            @PathVariable String accountNumber) {
        return ResponseEntity.ok(
                ApiResponse.ok("Recipient retrieved", walletService.getRecipient(user.getId(), accountNumber)));
    }

    @GetMapping("/me/ledger")
    public ResponseEntity<ApiResponse<List<LedgerEntryResponse>>> getMyLedger(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(ApiResponse.ok("Ledger retrieved", walletService.getMyLedger(user.getId())));
    }
}
