package com.stockpulse;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class InventoryTest {
    private final JdbcClient sql = mock(JdbcClient.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-30T23:59:00Z"), ZoneOffset.UTC);
    private final Inventory inventory = new Inventory(sql, clock);

    @Test
    void inventoryCalendarUsesConfiguredClock() {
        assertThat(inventory.today()).isEqualTo(LocalDate.of(2026, 12, 30));
    }

    @Test
    void unsupportedWindowDoesNotQueryDatabase() {
        assertThatThrownBy(() -> inventory.expiring(8)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(sql);
    }

    @Test
    void nonpositiveMovementDoesNotQueryDatabase() {
        assertThatThrownBy(() -> inventory.move(1, Inventory.Kind.SALE, 0, "staff"))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(sql);
    }
}
