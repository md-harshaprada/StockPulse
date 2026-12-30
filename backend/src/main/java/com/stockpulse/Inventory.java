package com.stockpulse;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Inventory {
    public enum Kind { RESTOCK, SALE, RETURN, DAMAGE, EXPIRY_WRITE_OFF, SALE_REVERSAL }

    public record Batch(long id, long productId, String code, LocalDate expiry, int quantity, BigDecimal unitCost) {}
    public record Movement(long id, long batchId, Kind kind, int quantity, BigDecimal unitCost) {}

    private final JdbcClient sql;
    private final Clock clock;

    Inventory(JdbcClient sql, Clock clock) {
        this.sql = sql;
        this.clock = clock;
    }

    LocalDate today() {
        return LocalDate.now(clock);
    }

    List<Map<String, Object>> products(String search) {
        return sql.sql("""
                SELECT p.*, COALESCE((SELECT sum(b.quantity) FROM batch b
                  WHERE b.product_id=p.id AND b.expiry>=?), 0) AS stock
                FROM product p
                WHERE strpos(lower(p.name), lower(?)) > 0 OR strpos(lower(p.category), lower(?)) > 0
                   OR ? = ''
                ORDER BY lower(name), id
                """).params(today(), search, search, search).query().listOfRows();
    }

    long createProduct(String name, String category, int threshold, BigDecimal cost) {
        return sql.sql("""
                INSERT INTO product (name, category, low_stock_threshold, unit_cost)
                VALUES (?, ?, ?, ?) RETURNING id
                """).params(name.strip(), category.strip(), threshold, cost).query(Long.class).single();
    }

    void updateProduct(long id, String name, String category, int threshold, BigDecimal cost) {
        if (sql.sql("""
                UPDATE product SET name=?, category=?, low_stock_threshold=?, unit_cost=? WHERE id=?
                """).params(name.strip(), category.strip(), threshold, cost, id).update() == 0) {
            throw missing("Product");
        }
    }

    List<Map<String, Object>> batches() {
        return sql.sql("""
                SELECT b.*, p.name AS product FROM batch b JOIN product p ON p.id=b.product_id
                ORDER BY b.expiry, b.id
                """).query().listOfRows();
    }

    List<Map<String, Object>> expiring(int days) {
        if (!List.of(7, 14, 30).contains(days)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose 7, 14, or 30 days");
        }
        return expiring(today(), days);
    }

    private List<Map<String, Object>> expiring(LocalDate now, int days) {
        return sql.sql("""
                SELECT b.*, p.name AS product FROM batch b JOIN product p ON p.id=b.product_id
                WHERE b.quantity > 0 AND b.expiry BETWEEN ? AND ? ORDER BY b.expiry, b.id
                """).params(now, now.plusDays(days)).query().listOfRows();
    }

    Map<String, Object> waste() {
        return sql.sql("""
                SELECT
                    (SELECT COALESCE(sum(quantity * unit_cost), 0) FROM batch
                        WHERE expiry BETWEEN ? AND ?) AS at_risk,
                    (SELECT COALESCE(sum(quantity * unit_cost), 0) FROM batch
                        WHERE expiry < ?) AS expired_on_hand,
                    (SELECT COALESCE(sum(quantity * unit_cost), 0) FROM movement
                        WHERE kind IN ('DAMAGE', 'EXPIRY_WRITE_OFF')) AS recorded_loss
                """).params(today(), today().plusDays(7), today()).query().singleRow();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> dashboard() {
        LocalDate now = today();
        var totals = sql.sql("""
                SELECT count(*) AS products, count(*) FILTER (WHERE stock <= low_stock_threshold) AS low
                FROM (
                    SELECT p.low_stock_threshold, COALESCE(sum(b.quantity), 0) AS stock
                    FROM product p LEFT JOIN batch b ON b.product_id=p.id AND b.expiry>=?
                    GROUP BY p.id
                ) AS inventory
                """).param(now).query().singleRow();
        var expiring = expiring(now, 7);
        var sellFirst = sql.sql("""
                SELECT b.*, p.name AS product FROM batch b JOIN product p ON p.id=b.product_id
                WHERE b.quantity > 0 AND b.expiry >= ? ORDER BY b.expiry, b.id LIMIT 1
                """).param(now).query().listOfRows().stream().findFirst().orElse(Map.of());
        BigDecimal atRisk = sql.sql("""
                SELECT COALESCE(sum(quantity * unit_cost), 0) FROM batch WHERE expiry BETWEEN ? AND ?
                """).params(now, now.plusDays(7)).query(BigDecimal.class).single();
        return Map.of("totalProducts", totals.get("products"), "lowStock", totals.get("low"),
                "expiring", expiring, "sellFirst", sellFirst, "atRisk", atRisk);
    }

    List<Map<String, Object>> movements() {
        return sql.sql("""
                SELECT m.*, b.code, EXISTS (
                    SELECT 1 FROM movement r WHERE r.reverses_id=m.id
                ) AS canceled
                FROM movement m JOIN batch b ON b.id=m.batch_id ORDER BY m.id DESC
                """).query().listOfRows();
    }

    @Transactional
    public long receive(long productId, String code, LocalDate expiry, int quantity, String actor) {
        requirePositive(quantity);
        if (expiry.isBefore(today())) {
            throw conflict("A new delivery cannot already be expired");
        }
        BigDecimal cost = sql.sql("SELECT unit_cost FROM product WHERE id=?").param(productId)
                .query(BigDecimal.class).optional().orElseThrow(() -> missing("Product"));
        long batchId;
        try {
            batchId = sql.sql("""
                    INSERT INTO batch (product_id, code, expiry, quantity, unit_cost)
                    VALUES (?, ?, ?, ?, ?) RETURNING id
                    """).params(productId, code.strip(), expiry, quantity, cost).query(Long.class).single();
        } catch (DuplicateKeyException exception) {
            throw conflict("This batch code already exists for the product");
        }
        insertMovement(batchId, Kind.RESTOCK, quantity, cost, actor);
        return batchId;
    }

    @Transactional
    public long move(long batchId, Kind kind, int quantity, String actor) {
        requirePositive(quantity);
        if (kind == Kind.SALE_REVERSAL) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use the cancellation endpoint");
        }
        Batch batch = lockBatch(batchId);
        boolean expired = batch.expiry().isBefore(today());
        if ((kind == Kind.SALE || kind == Kind.RESTOCK) && expired) {
            throw conflict("This batch has expired");
        }
        if (kind == Kind.EXPIRY_WRITE_OFF && !expired) {
            throw conflict("This batch has not expired");
        }
        int delta = switch (kind) {
            case SALE, DAMAGE, EXPIRY_WRITE_OFF -> -quantity;
            default -> quantity;
        };
        updateQuantity(batch, delta);
        return insertMovement(batchId, kind, quantity, batch.unitCost(), actor);
    }

    @Transactional
    public long cancel(long saleId, String actor) {
        Movement sale = sql.sql("""
                SELECT id, batch_id, kind, quantity, unit_cost FROM movement WHERE id=? FOR UPDATE
                """).param(saleId).query(Movement.class).optional().orElseThrow(() -> missing("Movement"));
        if (sale.kind() != Kind.SALE) {
            throw conflict("Only sales can be canceled");
        }
        var reversal = sql.sql("SELECT id FROM movement WHERE reverses_id=?").param(saleId)
                .query(Long.class).optional();
        if (reversal.isPresent()) {
            return reversal.get();
        }
        Batch batch = lockBatch(sale.batchId());
        updateQuantity(batch, sale.quantity());
        return sql.sql("""
                INSERT INTO movement (batch_id, kind, quantity, unit_cost, created_by, reverses_id)
                VALUES (?, 'SALE_REVERSAL', ?, ?, ?, ?) RETURNING id
                """).params(batch.id(), sale.quantity(), sale.unitCost(), actor, saleId)
                .query(Long.class).single();
    }

    private Batch lockBatch(long id) {
        return sql.sql("""
                SELECT id, product_id, code, expiry, quantity, unit_cost FROM batch WHERE id=? FOR UPDATE
                """).param(id).query(Batch.class).optional().orElseThrow(() -> missing("Batch"));
    }

    private void updateQuantity(Batch batch, int delta) {
        long updated = (long) batch.quantity() + delta;
        if (updated < 0) {
            throw conflict("Only " + batch.quantity() + " units are available in this batch");
        }
        if (updated > Integer.MAX_VALUE) {
            throw conflict("Batch quantity exceeds the supported limit");
        }
        sql.sql("UPDATE batch SET quantity=? WHERE id=?").params(updated, batch.id()).update();
    }

    private long insertMovement(long batchId, Kind kind, int quantity, BigDecimal cost, String actor) {
        return sql.sql("""
                INSERT INTO movement (batch_id, kind, quantity, unit_cost, created_by)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """).params(batchId, kind.name(), quantity, cost, actor).query(Long.class).single();
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quantity must be positive");
        }
    }

    private static ResponseStatusException missing(String entity) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, entity + " not found");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
