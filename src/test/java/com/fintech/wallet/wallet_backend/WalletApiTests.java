package com.fintech.wallet.wallet_backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fintech.wallet.wallet_backend.ledger.LedgerEntryRepository;
import com.fintech.wallet.wallet_backend.user.User;
import com.fintech.wallet.wallet_backend.user.UserRepository;
import com.fintech.wallet.wallet_backend.wallet.Wallet;
import com.fintech.wallet.wallet_backend.wallet.WalletRepository;
import com.fintech.wallet.wallet_backend.wallet.WalletStatus;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WalletApiTests {

    private static final AtomicLong SEQUENCE = new AtomicLong(10_000_000L);
    private static final String PASSWORD = "Test-pass-123";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private WalletRepository walletRepository;
    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    private record Account(String token, String email, String phone, String number) {
    }

    // ---------- Auth ----------

    @Test
    void registerCreatesAnEmptyActiveWallet() throws Exception {
        Account account = register();

        getAs(account, "/api/v1/wallets/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accountNumber").value(account.number()))
                .andExpect(jsonPath("$.data.currency").value("USD"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
        assertBalance(account, "0");
    }

    @Test
    void duplicateEmailIsRejectedRegardlessOfCase() throws Exception {
        Account account = register();

        postJson("/api/v1/auth/register", registerBody(account.email().toUpperCase(), nextPhone(), PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Email is already registered"));
    }

    @Test
    void invalidRegistrationReturnsFieldErrors() throws Exception {
        postJson("/api/v1/auth/register", registerBody("not-an-email", nextPhone(), "short"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Invalid email format")))
                .andExpect(jsonPath("$.message", containsString("at least 8 characters")));
    }

    @Test
    void loginAcceptsEmailInAnyCaseAndPhoneNumber() throws Exception {
        Account account = register();

        login("  " + account.email().toUpperCase() + " ", PASSWORD).andExpect(status().isOk());
        login(" " + account.phone() + " ", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void passwordWithSurroundingSpacesCanLogIn() throws Exception {
        String email = nextEmail();
        String password = "  " + PASSWORD + " ";
        postJson("/api/v1/auth/register", registerBody(email, nextPhone(), password)).andExpect(status().isCreated());

        login(email, password).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordAndUnknownUserReturn401() throws Exception {
        Account account = register();

        login(account.email(), "wrong-password").andExpect(status().isUnauthorized());
        login("nobody@example.com", PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void missingOrInvalidTokenReturns401() throws Exception {
        mvc.perform(get("/api/v1/wallets/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/wallets/me").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disabledUserCannotLogInOrUseExistingToken() throws Exception {
        Account account = register();
        User user = userRepository.findByEmail(account.email()).orElseThrow();
        user.setActive(false);
        userRepository.save(user);

        login(account.email(), PASSWORD).andExpect(status().isForbidden());
        getAs(account, "/api/v1/wallets/me").andExpect(status().isUnauthorized());
    }

    @Test
    void tokenOfDeletedUserReturns401() throws Exception {
        Account account = register();
        walletRepository.delete(walletRepository.findByAccountNumber(account.number()).orElseThrow());
        userRepository.delete(userRepository.findByEmail(account.email()).orElseThrow());

        getAs(account, "/api/v1/wallets/me").andExpect(status().isUnauthorized());
    }

    // ---------- Deposit and transfer ----------

    @Test
    void depositIncreasesBalanceAndWritesCreditEntry() throws Exception {
        Account account = register();

        deposit(account, key(), "100.50")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.type").value("DEPOSIT"))
                .andExpect(jsonPath("$.data.createdAt").exists());

        assertBalance(account, "100.50");
        getAs(account, "/api/v1/wallets/me/ledger")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].direction").value("CREDIT"));
    }

    @Test
    void transferMovesMoneyAndWritesBothLedgerSides() throws Exception {
        Account sender = register();
        Account receiver = register();
        deposit(sender, key(), "100").andExpect(status().isCreated());

        transfer(sender, key(), receiver.number(), "30.25").andExpect(status().isCreated());

        assertBalance(sender, "69.75");
        assertBalance(receiver, "30.25");
        getAs(sender, "/api/v1/wallets/me/ledger")
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].type").value("P2P_TRANSFER"))
                .andExpect(jsonPath("$.data[?(@.type == 'P2P_TRANSFER')].direction").value("DEBIT"));
        getAs(receiver, "/api/v1/wallets/me/ledger")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].direction").value("CREDIT"));
    }

    @Test
    void rejectedTransfersDoNotChangeBalance() throws Exception {
        Account sender = register();
        Account receiver = register();
        deposit(sender, key(), "50").andExpect(status().isCreated());

        transfer(sender, key(), receiver.number(), "50.01").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Insufficient balance"));
        transfer(sender, key(), sender.number(), "10").andExpect(status().isBadRequest());
        transfer(sender, key(), "WAL-0000000000", "10").andExpect(status().isNotFound());
        transfer(sender, key(), receiver.number(), "-10").andExpect(status().isBadRequest());

        assertBalance(sender, "50");
        assertBalance(receiver, "0");
    }

    @Test
    void accountNumberCaseCannotBypassSelfTransferCheck() throws Exception {
        Account sender = register();
        Account receiver = register();
        deposit(sender, key(), "50").andExpect(status().isCreated());

        transfer(sender, key(), sender.number().toLowerCase(), "10").andExpect(status().isBadRequest());
        assertBalance(sender, "50");

        transfer(sender, key(), receiver.number().toLowerCase(), "10").andExpect(status().isCreated());
        assertBalance(sender, "40");
        assertBalance(receiver, "10");
    }

    @Test
    void frozenWalletCannotReceiveMoney() throws Exception {
        Account sender = register();
        Account receiver = register();
        deposit(sender, key(), "50").andExpect(status().isCreated());
        Wallet wallet = walletRepository.findByAccountNumber(receiver.number()).orElseThrow();
        wallet.setStatus(WalletStatus.FROZEN);
        walletRepository.save(wallet);

        transfer(sender, key(), receiver.number(), "10").andExpect(status().isConflict());
        assertBalance(sender, "50");
    }

    // ---------- Recipient lookup ----------

    @Test
    void recipientLookupReturnsOnlyNameAndAccountNumber() throws Exception {
        Account sender = register();
        Account receiver = register();

        getAs(sender, "/api/v1/wallets/recipients/" + receiver.number().toLowerCase())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Test User"))
                .andExpect(jsonPath("$.data.accountNumber").value(receiver.number()))
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void recipientLookupRejectsUnusableAccounts() throws Exception {
        Account sender = register();
        Account frozen = register();
        Wallet wallet = walletRepository.findByAccountNumber(frozen.number()).orElseThrow();
        wallet.setStatus(WalletStatus.FROZEN);
        walletRepository.save(wallet);
        String url = "/api/v1/wallets/recipients/";

        getAs(sender, url + "WAL-0000000000").andExpect(status().isNotFound());
        getAs(sender, url + sender.number()).andExpect(status().isBadRequest());
        getAs(sender, url + frozen.number()).andExpect(status().isConflict());
        mvc.perform(get(url + frozen.number())).andExpect(status().isUnauthorized());
    }

    // ---------- Idempotency ----------

    @Test
    void replayingSameRequestReturnsSameTransactionOnce() throws Exception {
        Account sender = register();
        Account receiver = register();
        deposit(sender, key(), "100").andExpect(status().isCreated());
        String key = key();

        String first = reference(transfer(sender, key, receiver.number(), "10"));
        String second = reference(transfer(sender, key, receiver.number(), "10.00"));

        assertThat(second).isEqualTo(first);
        assertBalance(sender, "90");
        assertBalance(receiver, "10");
    }

    @Test
    void reusingKeyWithDifferentPayloadOrUserReturns409() throws Exception {
        Account sender = register();
        Account receiver = register();
        Account other = register();
        deposit(sender, key(), "100").andExpect(status().isCreated());
        String key = key();
        transfer(sender, key, receiver.number(), "10").andExpect(status().isCreated());

        transfer(sender, key, receiver.number(), "20").andExpect(status().isConflict());
        transfer(sender, key, other.number(), "10").andExpect(status().isConflict());
        deposit(sender, key, "10").andExpect(status().isConflict());
        deposit(other, key, "10").andExpect(status().isConflict());

        assertBalance(sender, "90");
        assertBalance(other, "0");
    }

    // ---------- Error format ----------

    @Test
    void requestErrorsUseTheRightStatusAndUnifiedBody() throws Exception {
        Account account = register();
        String auth = "Bearer " + account.token();

        mvc.perform(post("/api/v1/wallets/deposit").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing required header: Idempotency-Key"));
        mvc.perform(post("/api/v1/wallets/deposit").header("Authorization", auth).header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": \"abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        getAs(account, "/api/v1/unknown").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
        getAs(account, "/api/v1/wallets/deposit").andExpect(status().isMethodNotAllowed());
    }

    // ---------- Concurrency ----------

    @Test
    void concurrentTransfersNeverOverspend() throws Exception {
        Account sender = register();
        Account receiver = register();
        deposit(sender, key(), "50").andExpect(status().isCreated());

        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(() -> statusOf(transfer(sender, key(), receiver.number(), "10")));
        }
        List<Integer> statuses = runTogether(calls);

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(5);
        assertThat(statuses).filteredOn(s -> s == 400).hasSize(5);
        assertBalance(sender, "0");
        assertBalance(receiver, "50");
    }

    @Test
    void oppositeConcurrentTransfersDoNotDeadlock() throws Exception {
        Account a = register();
        Account b = register();
        deposit(a, key(), "100").andExpect(status().isCreated());
        deposit(b, key(), "100").andExpect(status().isCreated());

        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            calls.add(() -> statusOf(transfer(a, key(), b.number(), "10")));
            calls.add(() -> statusOf(transfer(b, key(), a.number(), "10")));
        }

        assertThat(runTogether(calls)).containsOnly(201);
        assertBalance(a, "100");
        assertBalance(b, "100");
    }

    @Test
    void concurrentRequestsWithSameKeyApplyOnce() throws Exception {
        Account account = register();
        String key = key();

        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            calls.add(() -> statusOf(deposit(account, key, "10")));
        }

        assertThat(runTogether(calls)).contains(201).containsAnyOf(201, 409).doesNotContain(500);
        assertBalance(account, "10");
        Long walletId = walletRepository.findByAccountNumber(account.number()).orElseThrow().getId();
        assertThat(ledgerEntryRepository.findByWalletIdOrderByIdDesc(walletId)).hasSize(1);
    }

    // ---------- Helpers ----------

    private Account register() throws Exception {
        String email = nextEmail();
        String phone = nextPhone();
        String json = postJson("/api/v1/auth/register", registerBody(email, phone, PASSWORD))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return new Account(JsonPath.read(json, "$.data.token"), email, phone,
                JsonPath.read(json, "$.data.accountNumber"));
    }

    private ResultActions login(String identifier, String password) throws Exception {
        return postJson("/api/v1/auth/login",
                "{\"identifier\":\"%s\",\"password\":\"%s\"}".formatted(identifier, password));
    }

    private ResultActions deposit(Account account, String key, String amount) throws Exception {
        return postMoney(account, key, "/api/v1/wallets/deposit", "{\"amount\":%s}".formatted(amount));
    }

    private ResultActions transfer(Account account, String key, String target, String amount) throws Exception {
        return postMoney(account, key, "/api/v1/wallets/transfer",
                "{\"targetAccountNumber\":\"%s\",\"amount\":%s}".formatted(target, amount));
    }

    private ResultActions postMoney(Account account, String key, String url, String body) throws Exception {
        return mvc.perform(post(url)
                .header("Authorization", "Bearer " + account.token())
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions postJson(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions getAs(Account account, String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + account.token()));
    }

    private void assertBalance(Account account, String expected) {
        assertThat(walletRepository.findByAccountNumber(account.number()).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal(expected));
    }

    private static String reference(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.data.referenceCode");
    }

    private static int statusOf(ResultActions result) {
        return result.andReturn().getResponse().getStatus();
    }

    private static List<Integer> runTogether(List<Callable<Integer>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static String registerBody(String email, String phone, String password) {
        return "{\"fullName\":\"Test User\",\"email\":\"%s\",\"phoneNumber\":\"%s\",\"password\":\"%s\"}"
                .formatted(email, phone, password);
    }

    private static String nextEmail() {
        return "user" + SEQUENCE.incrementAndGet() + "@example.com";
    }

    private static String nextPhone() {
        return "09" + SEQUENCE.incrementAndGet();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }
}
