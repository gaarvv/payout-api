package io.github.gaarvv.payouts.account;

import java.util.List;
import java.util.UUID;

import io.github.gaarvv.payouts.web.Outcome;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/accounts")
class AccountController {

    record NewAccount(@NotBlank @Size(max = 100) @Pattern(regexp = "\\P{Cntrl}*") String ownerName) {
    }

    record NewDeposit(@NotNull @Positive @Max(1_000_000_000L) Long amountPaise) { // at most ₹1 crore
    }

    private final AccountService accounts;

    AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Account create(@Valid @RequestBody NewAccount body) {
        return accounts.create(body.ownerName());
    }

    @GetMapping("/{id}")
    Account get(@PathVariable UUID id) {
        return accounts.get(id);
    }

    @GetMapping("/{id}/ledger")
    List<LedgerEntry> ledger(@PathVariable UUID id) {
        return accounts.ledger(id);
    }

    @PostMapping("/{id}/deposits")
    ResponseEntity<Deposit> deposit(@PathVariable UUID id,
                                    @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String key,
                                    @Valid @RequestBody NewDeposit body) {
        Outcome<Deposit> outcome = accounts.deposit(id, key, body.amountPaise());
        return outcome.toResponse();
    }
}
