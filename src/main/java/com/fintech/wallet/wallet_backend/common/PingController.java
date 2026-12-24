package com.fintech.wallet.wallet_backend.common;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public and cheap: an uptime service calls it every few minutes so the free
 * Render instance never goes to sleep. It does not touch the database.
 */
@RestController
public class PingController {

    @GetMapping("/api/v1/ping")
    public ResponseEntity<ApiResponse<String>> ping() {
        return ResponseEntity.ok(ApiResponse.ok("Service is up", "pong"));
    }
}
