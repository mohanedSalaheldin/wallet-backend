package com.fintech.wallet.wallet_backend.wallet;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class RecipientResponse {
    private String accountNumber;
    private String fullName;
}
