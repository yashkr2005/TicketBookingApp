package com.tatkal.booking.common.controller;

import com.tatkal.booking.common.utils.HmacVerifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {

    @Value("${app.webhook.secret:}")
    private String webhookSecret;

    @PostMapping("/payments")
    public ResponseEntity<String> paymentWebhook(@RequestBody String payload,
                                                @RequestHeader(value = "X-Signature", required = false) String signature) {
        if (webhookSecret == null || webhookSecret.isBlank()) {
            return ResponseEntity.status(503).body("webhook secret not configured");
        }
        if (!HmacVerifier.verify(payload, signature, webhookSecret)) {
            return ResponseEntity.status(401).body("invalid signature");
        }
        // Process verified payload here (idempotent).
        return ResponseEntity.ok("received");
    }
}