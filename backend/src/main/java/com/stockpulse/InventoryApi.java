package com.stockpulse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class InventoryApi {
    public record ProductInput(@NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 80) String category, @PositiveOrZero int lowStockThreshold,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal unitCost) {}
    public record Delivery(@Positive long productId, @NotBlank @Size(max = 80) String code,
            @NotNull LocalDate expiry, @Positive int quantity) {}
    public record Change(@Positive long batchId, @NotNull Inventory.Kind kind, @Positive int quantity) {}

    private final Inventory inventory;
    private final Accounts accounts;

    InventoryApi(Inventory inventory, Accounts accounts) {
        this.inventory = inventory;
        this.accounts = accounts;
    }

    @GetMapping("/me")
    Map<String, Object> me(Authentication auth) {
        var state = accounts.credentialState(auth.getName());
        return Map.of("username", auth.getName(), "role", auth.getAuthorities().iterator().next().getAuthority(),
                "canChangePassword", state.isPresent(),
                "passwordChangeRequired", state.map(Accounts.CredentialState::passwordChangeRequired).orElse(false));
    }

    @GetMapping("/products")
    List<Map<String, Object>> products(@RequestParam(defaultValue = "") String search) {
        return inventory.products(search);
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Long> create(@Valid @RequestBody ProductInput input) {
        return Map.of("id", inventory.createProduct(input.name(), input.category(),
                input.lowStockThreshold(), input.unitCost()));
    }

    @PutMapping("/products/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void update(@PathVariable long id, @Valid @RequestBody ProductInput input) {
        inventory.updateProduct(id, input.name(), input.category(), input.lowStockThreshold(), input.unitCost());
    }

    @GetMapping("/batches")
    List<Map<String, Object>> batches() {
        return inventory.batches();
    }

    @PostMapping("/batches")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Long> receive(@Valid @RequestBody Delivery input, Authentication auth) {
        return Map.of("id", inventory.receive(input.productId(), input.code(), input.expiry(),
                input.quantity(), auth.getName()));
    }

    @GetMapping("/expiry")
    List<Map<String, Object>> expiry(@RequestParam(defaultValue = "7") int days) {
        return inventory.expiring(days);
    }

    @GetMapping("/dashboard")
    Map<String, Object> dashboard() {
        return inventory.dashboard();
    }

    @GetMapping("/movements")
    List<Map<String, Object>> movements() {
        return inventory.movements();
    }

    @PostMapping("/movements")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Long> move(@Valid @RequestBody Change input, Authentication auth) {
        return Map.of("id", inventory.move(input.batchId(), input.kind(), input.quantity(), auth.getName()));
    }

    @PostMapping("/movements/{id}/cancel")
    Map<String, Long> cancel(@PathVariable long id, Authentication auth) {
        return Map.of("id", inventory.cancel(id, auth.getName()));
    }

    @GetMapping("/waste")
    Map<String, Object> waste() {
        return inventory.waste();
    }
}
