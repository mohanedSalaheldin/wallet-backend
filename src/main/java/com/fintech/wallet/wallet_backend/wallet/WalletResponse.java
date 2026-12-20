package com.fintech.wallet.wallet_backend.wallet;

import java.math.BigDecimal;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class WalletResponse {
    private String accountNumber;
    private BigDecimal balance;
    private String currency;
    private String status;
}
