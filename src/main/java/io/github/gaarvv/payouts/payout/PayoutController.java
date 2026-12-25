package io.github.gaarvv.payouts.payout;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PayoutController {

    record NewPayout(
            @NotNull @Positive @Max(1_000_000_000L) Long amountPaise, // at most ₹1 crore
            @NotNull @Size(max = 100) @Pattern(regexp = "[A-Za-z0-9._-]+@[A-Za-z0-9.-]+") String destination) {
    }

    private final PayoutService payouts;

    PayoutController(PayoutService payouts) {
        this.payouts = payouts;
    }

    @PostMapping("/accounts/{accountId}/payouts")
    ResponseEntity<Payout> request(@PathVariable UUID accountId,
                                   @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String key,
                                   @Valid @RequestBody NewPayout body) {
        return payouts.request(accountId, key, body.amountPaise(), body.destination()).toResponse();
    }

    @GetMapping("/payouts/{id}")
    Payout get(@PathVariable UUID id) {
        return payouts.get(id);
    }
}
