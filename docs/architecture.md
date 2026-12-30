# StockPulse architecture

```mermaid
flowchart LR
    User[Owner or staff] --> Angular[Angular dashboard]
    Angular -->|Same origin REST| Spring[Spring Boot and Spring Security]
    Spring -->|JDBC transactions| Postgres[(PostgreSQL)]
    Flyway[Flyway schema migrations] --> Postgres
```

The Docker image packages Angular with Spring Boot. Deploy both as one Render web service and connect it to PostgreSQL.

Products store catalog values and low-stock thresholds. Batches store their own expiry, available quantity, and acquisition cost snapshot. Movements record the type, quantity, cost, actor, and creation time. Foreign keys preserve the audit trail.

Stock movement transactions lock the batch row before checking or changing quantity. Sale cancellation locks the sale, restores the quantity, and inserts a reversal in one transaction. A unique reference to the original sale guarantees at most one reversal per sale. Repeating a cancellation returns the existing reversal ID.

Expiry rules use UTC dates. A batch remains sellable through its expiry date. Windows include today and their final day. Sell First picks the earliest expiry among sellable batches and breaks ties by batch ID. Waste risk values on-hand units at batch cost. Recorded waste uses movement cost snapshots for damage and expiry write-offs.

## REST API

Send HTTP Basic credentials for all `/api` requests. Use HTTPS for hosted requests. Mutations require `X-StockPulse-Client: StockPulse`; the app serves the API and UI on one origin and does not enable cross-origin requests. JSON dates use `YYYY-MM-DD`.

| Method | Path | Purpose or request body |
| --- | --- | --- |
| GET | `/health` | Public application health endpoint |
| GET | `/api/me` | Account and role |
| GET | `/api/dashboard` | Catalog count, low-stock count, expiry and waste risk |
| GET | `/api/products?search=milk` | Search by name or category |
| POST | `/api/products` | Owner only. Accepts `name`, `category`, `lowStockThreshold`, and `unitCost`. |
| PUT | `/api/products/{id}` | Owner only. Same fields as creation. |
| GET | `/api/batches` | Batch inventory |
| POST | `/api/batches` | Accepts `productId`, `code`, `expiry`, and `quantity`. |
| GET | `/api/expiry?days=7` | Accepts 7, 14, or 30. |
| GET | `/api/movements` | Movement history including cancellations |
| POST | `/api/movements` | Accepts `batchId`, `kind`, and `quantity`. Kinds are `SALE`, `RESTOCK`, `RETURN`, `DAMAGE`, and `EXPIRY_WRITE_OFF`. |
| POST | `/api/movements/{id}/cancel` | Cancel a sale. Safe to retry. |
| GET | `/api/waste` | Owner-only at-risk, expired, and recorded waste totals |

Invalid input returns 400. Missing authentication returns 401. Insufficient permissions return 403. A missing entity returns 404. A stock or expiry conflict returns 409.
