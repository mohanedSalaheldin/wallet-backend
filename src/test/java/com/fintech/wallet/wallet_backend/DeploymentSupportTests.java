package com.fintech.wallet.wallet_backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.fintech.wallet.wallet_backend.config.DemoDataSeeder;
import com.fintech.wallet.wallet_backend.ledger.LedgerEntryRepository;
import com.fintech.wallet.wallet_backend.ledger.TransactionRepository;
import com.fintech.wallet.wallet_backend.user.UserRepository;
import com.fintech.wallet.wallet_backend.wallet.WalletRepository;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeploymentSupportTests {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private DemoDataSeeder seeder;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private WalletRepository walletRepository;
    @Autowired
    private TransactionRepository transactionRepository;
    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Test
    void pingIsPublic() throws Exception {
        mvc.perform(get("/api/v1/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("pong"));
    }

    @Test
    void swaggerIsPublic() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Wallet API"))
                .andExpect(jsonPath("$.paths['/api/v1/wallets/transfer']").exists());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void seedsAnEmptyDatabaseOnlyOnce() {
        // Test database only (profile "test"); other tests create their own users.
        ledgerEntryRepository.deleteAllInBatch();
        transactionRepository.deleteAllInBatch();
        walletRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();

        assertThat(seeder.seedIfEmpty()).isTrue();

        assertThat(userRepository.count()).isEqualTo(2);
        assertThat(balanceOf("sara@demo.wallet")).isEqualByComparingTo("850");
        assertThat(balanceOf("omar@demo.wallet")).isEqualByComparingTo("150");
        assertThat(ledgerEntryRepository.count()).isEqualTo(3);

        assertThat(seeder.seedIfEmpty()).isFalse();
        assertThat(userRepository.count()).isEqualTo(2);
    }

    private BigDecimal balanceOf(String email) {
        Long userId = userRepository.findByEmailOrPhoneNumber(email).orElseThrow().getId();
        return walletRepository.findByUserId(userId).orElseThrow().getBalance();
    }
}
