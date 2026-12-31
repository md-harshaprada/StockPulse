# StockPulse

StockPulse helps a small retailer receive inventory by batch, sell the earliest-expiring stock first, and track the cost of waste.

The overview follows the approved design prototype. The Angular application includes a product catalog, batch receiving, 7-, 14-, and 30-day expiry views, movement history, waste analytics, and owner and staff sign-in.

## Run locally

Install Docker with the Compose plugin. Copy `.env.example` to `.env` and set a database password. Configure signup codes or legacy sign-in credentials as described below. The app starts with an empty inventory.

```sh
cp .env.example .env
docker compose up --build
```

Open [StockPulse](http://localhost:8080).

### Set up owner and staff access

Set `STOCKPULSE_OWNER_SIGNUP_CODE` in your local environment or Render service settings to enable owner signup. Generate a random code with `openssl rand -hex 32`. Keep the code private and rotate it or remove it when you finish provisioning owners.

From the sign-in page, choose **Create a store owner account**. Enter your full name, designation, contact number, username, password, and owner signup code. Once signed in, go to **Staff profiles → Add staff member**. Enter the staff member’s full name, designation, contact number, staff ID, and initial password. Share the sign-in details privately. On first sign-in, staff must replace the starter password before using inventory. Staff can change their password again from **Profile → Change password**, using their current password. A successful password change signs them out and invalidates older sessions. Both roles share the store inventory and can receive batches and record stock movements. Owners can also edit products and view waste analytics.

Open the header account menu to reach **Profile** or **Sign out**. Owners can edit their own personal details and view the staff directory. Staff profiles are read-only after creation, including for existing staff who may have missing details.

Refreshing the browser keeps you signed in until you sign out, the server restarts, or the session expires after 30 minutes of inactivity.

The existing `owner` and `staff` usernames still work when their corresponding `STOCKPULSE_OWNER_PASSWORD` and `STOCKPULSE_STAFF_PASSWORD` variables are set. Use distinct passwords of 12–72 UTF-8 bytes. Leave those variables unset to use signup accounts exclusively.

For separate development servers, use JDK 17, Maven, Node.js 24.15 or newer within the Node 24 line, and PostgreSQL 16. Start the database with `docker compose up -d db`. Export the database password and whichever account settings you configured in `.env`, then run:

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
3. Configure an owner signup code or legacy sign-in credentials in Render. Set `STOCKPULSE_SECURE_COOKIE=true` for the hosted HTTPS service. Set the health check path to `/health`. Flyway applies the schema on startup.
4. Open the HTTPS service URL and sign in. Add a product, receive two batches, record a sale, and confirm that canceling it restores stock.
5. For CI-gated deployment, enable Render's **After CI Checks Pass** auto-deploy setting for the linked branch.

[Render Docker deployment](https://render.com/docs/docker) · [Connecting GitHub](https://render.com/docs/git-provider) · [Deploy controls](https://render.com/docs/deploys)

## Documentation

- [Architecture and REST API](docs/architecture.md)
- [Codex evidence pack](docs/evidence-pack.md)
