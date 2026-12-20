package com.fintech.wallet.wallet_backend.wallet;

import com.fintech.wallet.wallet_backend.ledger.TransactionStatus;
import com.fintech.wallet.wallet_backend.ledger.TransactionType;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Builder
public class TransactionResponse {
    private String referenceCode;
    private TransactionType type;
    private TransactionStatus status;
    private BigDecimal amount;
    private String currency;
    private String description;
    private Instant createdAt;
}
