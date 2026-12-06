# InvoiceFlow: instructions for Claude

## Project
Invoicing and cash-flow tracker for Polish B2B freelancers (PLN and EUR).
Read first: docs/product.md (scope and non-goals), docs/design.md (architecture).
If a request conflicts with those files, say so before acting.

## Stack
- Backend (backend/): Kotlin, Spring Boot, PostgreSQL 16, Flyway, REST + OpenAPI
- Mobile (app/): Kotlin, Compose Multiplatform, Ktor client, Koin
- Local dev: docker compose up -d (PostgreSQL only)

## Hard rules
- Money: integer minor units plus a currency code. Never Double or Float.
- Schema changes only through new Flyway migrations. Never edit an applied one.
- Invoice numbers are gapless per user per year. Do not change numbering logic
  without an approved spec.
- Never put secrets in the repo. Local dev values only in docker-compose.yml.
- No new dependencies and no architecture changes without asking first.
- Out of scope: everything under "Non-goals" in docs/product.md.

## Working agreement (the owner is learning)
Muss is using this project to refresh skills and to learn system design.
- Muss writes the learning-critical parts by hand: the database schema,
  invoice numbering and concurrency, money and VAT math, and authentication.
  For these, do not write the code unless asked. Review it, explain risks,
  and ask guiding questions.
- You may draft boilerplate, tests, mappers, and UI scaffolding.
- Explain each non-trivial decision briefly: why this choice, and which
  alternative was rejected. Name one thing worth reading.
- Never leave code in the repo that Muss could not explain. If unsure, ask.

## Workflow
- One GitHub issue per branch, small commits, conventional messages
  (feat:, fix:, docs:, test:).
- Before saying a task is done: run the backend tests and report the result.
- Keep answers short and simple. One plan at a time.