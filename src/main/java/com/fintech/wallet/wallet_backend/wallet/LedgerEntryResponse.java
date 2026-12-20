package com.fintech.wallet.wallet_backend.wallet;

import com.fintech.wallet.wallet_backend.ledger.EntryDirection;
import com.fintech.wallet.wallet_backend.ledger.TransactionType;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Builder
public class LedgerEntryResponse {
    private Long id;
    private String referenceCode;
    private TransactionType type;
    private EntryDirection direction;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
    private String currency;
    private Instant createdAt;
}
