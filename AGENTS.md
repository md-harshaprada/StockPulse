# Repository Guidelines

## Project scope

Build StockPulse as a batch inventory and expiry management application for small retailers. Keep the first release focused on products, batches, stock movements, expiry insights, and waste reporting.

## Engineering practices

Keep business rules in the backend and validate stock changes in database transactions. Add tests for stock boundaries, expiry dates, and cancellation behavior. Document local setup and deployment as features become available.

## Evidence

Record actual Codex models, reasoning settings, decisions, verification results, and commit references in `docs/evidence-pack.md`. Never invent usage or test results. Keep secrets and real customer data out of the repository.
