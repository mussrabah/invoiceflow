# InvoiceFlow

Invoicing and cash-flow tracker for Polish B2B freelancers (PLN and EUR).
Status: work in progress. See `docs/product.md` and `docs/design.md`.

> **Disclaimer:** InvoiceFlow is a tracker, not certified accounting software.
> Invoices it produces are tracking documents (PDF), not KSeF structured
> invoices. KSeF integration is out of scope.

> **Limitation (v1):** only active VAT payers are supported. VAT-exempt
> freelancers (zw, small-business exemption) can't use InvoiceFlow v1.
export DB_PASSWORD=invoiceflow_dev

## Run the backend locally

Prerequisites: Docker Desktop, JDK 21.

```bash
docker compose up -d
export DB_PASSWORD=<POSTGRES_PASSWORD from docker-compose.yml>
cd backend && ./gradlew bootRun
```

## Check that it works

```bash
curl localhost:8080/actuator/health
# {"groups":["liveness","readiness"],"status":"UP"}

docker compose exec db psql -U invoiceflow -d invoiceflow \
  -c "select version, description, success from flyway_schema_history;"
# one row: version 1, init, t
```

## Run the tests

Docker Desktop must be running (tests start their own PostgreSQL).

```bash
cd backend && ./gradlew test
```