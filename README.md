# StockPulse

StockPulse helps a small retailer receive inventory by batch, sell the earliest-expiring stock first, and track the cost of waste.

The overview follows the approved design prototype. The Angular application includes a product catalog, batch receiving, 7-, 14-, and 30-day expiry views, movement history, waste analytics, and owner and staff sign-in.

## Run locally

Install Docker with the Compose plugin. Copy `.env.example` to `.env` and set three strong, distinct passwords. Use 12 to 72 bytes for the owner and staff passwords. The app starts with an empty inventory.

```sh
cp .env.example .env
docker compose up --build
```

Open [StockPulse](http://localhost:8080) and sign in as `owner` or `staff`. The owner can add and edit products and view waste analytics. Both roles can receive batches and record stock movements. The demo configuration provisions one account per role through environment variables.

For separate development servers, use JDK 17, Maven, Node.js 24.15 or newer within the Node 24 line, and PostgreSQL 16. Start the database with `docker compose up -d db`. Export the three values you set in `.env`, then run:

```sh
mvn -f backend/pom.xml spring-boot:run
```

In a second terminal, run:

```sh
cd frontend
npm ci
npm start
```

Open [the Angular development server](http://localhost:4200). It proxies API requests to port 8080. Set `STOCKPULSE_DB_URL` and `STOCKPULSE_DB_USER` to use a different PostgreSQL instance. The default local URL is `jdbc:postgresql://localhost:5432/stockpulse`.

## Verification

```sh
mvn -f backend/pom.xml verify
cd frontend && npm ci && npm run build
```

The Maven suite includes Mockito unit tests and PostgreSQL Testcontainers tests. Run the full suite with a working Docker daemon. For a Docker-free test run, set `STOCKPULSE_TEST_DB_URL`, `STOCKPULSE_TEST_DB_USER`, and `STOCKPULSE_TEST_DB_PASSWORD` to an isolated, disposable PostgreSQL database. The suite creates and changes inventory in that database. GitHub Actions runs both build jobs for changes to `main` and for pull requests.

## Deploy on Render

1. Grant the Render GitHub app access to the StockPulse repository. Create a Render PostgreSQL database and a Docker web service in the same region. Select the repository root for the Docker build.
2. Set `STOCKPULSE_DB_URL` to `jdbc:postgresql://<internal-host>:5432/<database>`, and set `STOCKPULSE_DB_USER` and `STOCKPULSE_DB_PASSWORD` from the database connection details.
3. Set distinct `STOCKPULSE_OWNER_PASSWORD` and `STOCKPULSE_STAFF_PASSWORD` values in Render. Set the health check path to `/health`. Flyway applies the schema on startup.
4. Open the HTTPS service URL and sign in. Add a product, receive two batches, record a sale, and confirm that canceling it restores stock.
5. For CI-gated deployment, enable Render's **After CI Checks Pass** auto-deploy setting for the linked branch.

[Render Docker deployment](https://render.com/docs/docker) · [Connecting GitHub](https://render.com/docs/git-provider) · [Deploy controls](https://render.com/docs/deploys)

## Documentation

- [Architecture and REST API](docs/architecture.md)
- [Codex evidence pack](docs/evidence-pack.md)
