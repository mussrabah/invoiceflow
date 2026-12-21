# answer the questions

## Five decisions to make as you draft, with the tradeoffs:

1. Gapless numbering. Three options:
    A counter row locked with SELECT … FOR UPDATE
    A MAX(number) + 1 query with a unique constraint and retry
    An advisory lock

    **A.** Use counter row locked with SELCET ... FOR UPDATE; as it's easy to maintain, explicit and handles concurrent creation safely.

Note that PostgreSQL sequences are not gapless, because nextval isn't rolled back. Read the sequence section of the PostgreSQL manual, and the "Concurrency Control" chapter on transaction isolation. Which option would you pick, and why?

2. Immutability after issuing. Once an invoice is issued, changing the client's address must not change the invoice. Should an issued invoice copy (snapshot) the seller and buyer details? What would break if it didn't?
    **A.** yes we should keep a snapshot of the seller and buyer details otherwise we would end up breaking the integrity of our financial records.

3. Money columns. Store amounts as BIGINT minor units alongside a currency code. Where do you store the VAT amount, per line or computed on read?
    **A.** Stored per line.
4. Status and overdue. Store draft/issued/paid as a column, but compute overdue from due_date. Why is storing "overdue" a trap?
    **A.** Because it's not a fixed value (not permanent invoice state but a condition that changes with time). We want to also avoid race conditions and time depnedencies (database needs a job to update status) and also avoid redundancy since we have the status and the due_date and the paid_on

5. Foreign exchange rate. For EUR invoices, where does the NBP rate live, and why must it be fixed at the issue date?
    **A.** npb rate should live in invoices. The exchange rate used for the original tax calculation must remain reproducible. A later market movement must not silently change the original invoice's accounting values.
    
### Foreign key policy
Decision: clients are records owned by a freelancer, not user accounts.
Composition (profile, tokens, counters, invoice lines) uses ON DELETE CASCADE.
Financial references (client, invoice, payment, user -> invoices) use RESTRICT.
Clients are archived, not deleted. Issued invoices are never deleted.
Why: financial history must survive mistakes; a client portal is out of scope.
Alternative rejected: CASCADE everywhere (convenient, but one wrong DELETE
erases invoice history).

#### Cross-cutting (every table)

- Q: What type is each primary key (bigint identity or UUID), and why? Will IDs appear in URLs the mobile app sees?
- A: Usen UUID as it's easy to be uniquely generated in an offline-first envirenment.
- Q: Which columns can be NULL, and could you defend each one?
- A: NULL: Defined in tables
- Q: Is every timestamp timestamptz? Which columns are calendar dates (date) rather than moments in time?
- A: For invoices we use normal calendar dates but for keeping track of tuples - records - such as created_at or updated_at we use TIMESTAMPTZ because It stores an instant, normalized to UTC, and converts it to the session's time zone for display
- Q: Does every table that belongs to a user lead back to users, so "each user sees only their own data" can be enforced?
- A: Yes, each user sees only their own data, more imprtantly, indirect ownership. Although it can use a lot of joints operations but we're gonna use anyway.
- Q: What should ON DELETE do for each foreign key: restrict, cascade or nothing? Can an issued invoice ever be deleted?
- A: For invoices, we're going to use RESTRICT as legally obliged to retain (Art. 17(3)(b)) so that we can keep data after account deletion for 5 years. For invoice_lines, CASCADE as for clients it's RESTRICT and an archived_at attribute/Column so that when a user who owns those clients deletes his account we keep track of the date.
- Q: Which columns will you filter or join on? Do they have indexes? (Postgres doesn't index foreign keys automatically.)
- A: Will be discussed later

---

## Draft proposal for all eight tables (Claude, to confirm)

Status: as built in the sql.
Every column passes the three-question test: who needs it, can it be derived,
what breaks if it's wrong. "Dropped" lists columns that failed question 1.

Conventions
- PK: `uuid` with `DEFAULT gen_random_uuid()` (built into PG 13+). Why UUID:
  IDs in URLs are not guessable and the app can generate them before insert.
  Ownership checks are still the real protection. Rejected: bigint identity
  (smaller and faster, but leaks counts such as "user 42").
- Text: `text`, not `varchar(255)`. In Postgres they perform the same, and
  limits belong in a CHECK only where a real rule exists (NIP = 10 digits).
- Money: `bigint` minor units. Currency lives once, on the invoice.
- Every table gets `created_at timestamptz NOT NULL DEFAULT now()`. Tables that
  are edited also get `updated_at` (set by the app or a trigger).
- "Today" for the business means the Europe/Warsaw calendar date, never UTC.

### 1. users: login identity
| Column | Type / rule | Why |
|---|---|---|
| user_id | uuid PK | |
| email | text NOT NULL, unique on `lower(email)` | login identifier; case-insensitive |
| password_hash | text NOT NULL | never the plain password (algorithm: Muss's auth decision) |
| created_at, updated_at | timestamptz NOT NULL | audit |
| deleted_at | timestamptz NULL | account deletion = soft-delete + anonymise, because invoices RESTRICT the user row |

Dropped: names, phone, date of birth, last_login. No screen or calculation needs them.

### 2. business_profiles: the seller
| Column | Type / rule | Why |
|---|---|---|
| user_id | uuid PK, FK users ON DELETE CASCADE | the PK enforces 1:1 by construction |
| legal_name | text NOT NULL | seller name on the invoice (for a sole trader, usually includes the owner's name) |
| nip | text NOT NULL, CHECK 10 digits | required on the invoice; checksum validated in the app |
| street, postal_code, city | text NOT NULL | seller address on the invoice |
| country_code | char(2) NOT NULL DEFAULT 'PL' | |
| bank_account | text NOT NULL (IBAN) | the transfer section of the invoice |
| created_at, updated_at | | |

"Empty at sign-up, required before issuing": the row does not exist until
onboarding (J1) is submitted, so every column can be NOT NULL. Issuing requires
that the row exists.
Rejected: one row created at sign-up with nullable columns. The schema could
then no longer guarantee that issued invoices have a complete seller.
Dropped from the current draft: first/last_name (folded into legal_name),
business_email UNIQUE, website, phone, state, vat_number (the same as NIP for a
Polish sole trader; the EU VAT number is "PL" + NIP).

### 3. clients: the buyers
| Column | Type / rule | Why |
|---|---|---|
| client_id | uuid PK | |
| user_id | uuid NOT NULL FK users RESTRICT | owner |
| name | text NOT NULL | buyer name |
| tax_id | text NULL | Polish NIP, or the EU VAT number of a foreign client; NULL for a natural person |
| street, postal_code, city | text NOT NULL | buyer address |
| country_code | char(2) NOT NULL | EUR clients are often abroad |
| default_payment_days | int NOT NULL DEFAULT 14, CHECK 0..365 | prefills the due date |
| archived_at | timestamptz NULL | hidden from pickers; still referenced by old invoices |
| created_at, updated_at | | |

Unique `(user_id, tax_id)` where tax_id is not null (a partial unique index).
Archive vs delete: archive = invisible but intact. Delete is only possible
while no invoice references the client (RESTRICT).
Company vs person: there's no type column. A NULL tax_id already says "person".
The product is B2B anyway.

### 4. invoices: the header
| Column | Type / rule | Why |
|---|---|---|
| invoice_id | uuid PK | |
| user_id | uuid NOT NULL FK users RESTRICT | owner, and the counter scope |
| client_id | uuid NOT NULL FK clients RESTRICT | reference: "all invoices of this client" |
| status | text NOT NULL CHECK in (DRAFT, ISSUED, PAID) | lifecycle; overdue is never stored |
| number_year, number_seq | int NULL | NULL for drafts |
| number | text NULL | the formatted "FV/2026/001", frozen even if the format changes later |
| issue_date, sale_date, due_date | date NULL | set at issue; CHECK due_date >= issue_date |
| currency | char(3) NOT NULL CHECK in (PLN, EUR) | |
| fx_rate | numeric(10,4) NULL | NBP rate (4 decimals). A rate, not money, so numeric is right |
| fx_table_no, fx_rate_date | text, date NULL | proof of which NBP table was used |
| total_net, total_vat, total_gross | bigint NOT NULL DEFAULT 0 | sums of the lines, in invoice currency |
| total_vat_pln | bigint NULL | Polish law requires the VAT amount in PLN on foreign-currency invoices |
| seller_* snapshot | text NULL | legal_name, nip, address, bank_account copied at issue |
| buyer_* snapshot | text NULL | name, tax_id, address, country copied at issue |
| issued_at | timestamptz NULL | proves the DRAFT -> ISSUED transition |
| created_at, updated_at | | |
| version | int NOT NULL DEFAULT 0 | optimistic lock: two devices editing one draft |

Constraints that make the status rules hold in the database:
- `UNIQUE (user_id, number_year, number_seq)`.
- CHECK: status = DRAFT means number, issue_date, issued_at and snapshots are
  NULL. Any other status means they are all NOT NULL.
- CHECK: currency = PLN means fx_* is NULL. EUR and not DRAFT means fx_* is NOT NULL.

Snapshot vs reference: keep `client_id` for queries, and copy the details for
the legal document. Without the snapshot, editing a client's address silently
rewrites invoices already sent, and a regenerated PDF no longer matches the one
the client received.
Snapshot as columns, not `jsonb`: columns can be NOT NULL and CHECKed.
Rejected: jsonb (flexible, but the database can't enforce what's inside).
Stored totals: drafts recompute on every line change. Issued invoices are
immutable, so the totals can't drift after issue.
Rejected: computing on read (always correct, but the dashboard sums thousands
of invoices, and the legal total must not change if the rounding code changes).
PAID in status vs a row in payments: both are written in one transaction. The
status column keeps list filters simple.

### 5. invoice_lines
| Column | Type / rule | Why |
|---|---|---|
| invoice_line_id | uuid PK | |
| invoice_id | uuid NOT NULL FK invoices CASCADE | composition |
| position | int NOT NULL, UNIQUE (invoice_id, position) | stable order |
| description | text NOT NULL | |
| unit | text NOT NULL | e.g. szt., godz. |
| quantity | numeric(12,3) NOT NULL CHECK > 0 | 1.5 hours; quantity is not money |
| unit_price_net | bigint NOT NULL CHECK >= 0 | input, minor units |
| vat_rate | text NOT NULL CHECK in ('23','8','5','0') | a code, not a number, so 'zw'/'np' can be added later |
| net_amount, vat_amount, gross_amount | bigint NOT NULL | derived, but stored: per-line rounding is the legal result. CHECK net + vat = gross |

Inputs: quantity, unit_price_net, vat_rate. Everything else is derived by the
backend (Muss's money/VAT code). No currency column: the line inherits it.

### 6. payments
| Column | Type / rule | Why |
|---|---|---|
| payment_id | uuid PK | |
| invoice_id | uuid NOT NULL UNIQUE, FK invoices RESTRICT | at most one payment per invoice |
| paid_on | date NOT NULL | the date the user picks (J4) |
| recorded_at | timestamptz NOT NULL DEFAULT now() | audit: when it was entered |

No amount or currency column: full payment only, so the amount is the
invoice's total_gross. Storing it would only create a way to disagree.
If amount is stored later, a composite FK `(invoice_id, currency)` ->
`invoices(invoice_id, currency)` can enforce the currency.
Why a table instead of `invoices.paid_on`: it keeps the payment fact separate
from the document, and it gives undo a clear meaning (delete the row, status
goes back to ISSUED). Future partial payments are not a reason, because they
are a non-goal.
Honest alternative: `paid_on` on invoices is simpler and fine for the MVP.
Decide and record why.

### 7. invoice_counters
| Column | Type / rule | Why |
|---|---|---|
| user_id | uuid FK users CASCADE | |
| year | int | taken from issue_date, not from the server clock |
| last_number | int NOT NULL CHECK >= 0 | |
| PK | (user_id, year) | resets yearly |

Proposed strategy: one atomic "insert the row if missing, otherwise increment
it, and return the new value" statement (an upsert), in the same transaction
that issues the invoice.
- The row lock is held until commit, so a second issuer for the same user
  waits, then sees the incremented value.
- A rollback undoes the increment, so there are no gaps.
- The upsert also handles the first invoice of a new year, when two requests
  would otherwise both try to create the row.

Rejected:
- SELECT ... FOR UPDATE: works, but a missing row can't be locked, so the
  first invoice of each year needs a separate insert step that races.
- MAX(seq) + 1 with a unique constraint: correct only with a retry loop.
- Advisory lock: works, but the lock isn't tied to data, so one forgotten call
  breaks the guarantee.
- Sequences: nextval is never rolled back, which leaves gaps.

Order of operations: first move the invoice from DRAFT to ISSUED (the update
only matches if the invoice is still a draft), then take the number. A
double-tapped "Issue" then fails cleanly instead of consuming a number.
A test with N parallel issues must produce 1..N with no gaps (product success criterion).

### 8. refresh_tokens
| Column | Type / rule | Why |
|---|---|---|
| refresh_token_id | uuid PK | |
| user_id | uuid NOT NULL FK users CASCADE | |
| token_hash | bytea NOT NULL UNIQUE | SHA-256 of a random token. A database leak then yields no usable tokens |
| family_id | uuid NOT NULL | all rotations of one login; revoke the whole chain on reuse |
| expires_at | timestamptz NOT NULL | |
| used_at | timestamptz NULL | set when rotated. Presenting a used token = theft: revoke the family |
| revoked_at | timestamptz NULL | logout or theft |
| device_name | text NULL | "sign out other devices" |
| created_at | | |

SHA-256, not bcrypt: the token is long and random, so slow hashing adds
nothing, and lookup needs a deterministic hash.
Cleanup: a scheduled job deletes rows where expires_at is in the past.

### Indexes (answers "will be discussed later")
- clients(user_id), invoices(client_id), refresh_tokens(user_id),
  refresh_tokens(family_id), refresh_tokens(expires_at)
- invoices(user_id, status, due_date): invoice list filters and the dashboard
- Already covered by unique constraints: invoice_lines(invoice_id),
  payments(invoice_id), counters, invoice numbers

### Open questions (need a product decision)
1. Foreign EU clients. product.md lists VAT 23/8/5/0 only, but B2B services
   for EU companies are usually "np." (not subject to Polish VAT) with a
   reverse-charge note. Is that in scope for EUR invoices?
   A: yes
2. NBP rate date. design says "rate on issue date". The VAT law uses the last
   business day *before* the tax point. Which do we implement?
   A: the VAT laws
3. Account deletion: soft-delete + anonymise (proposed above), or no
   self-service deletion in the MVP?
   A: the proposed - soft-delete + anonymise
4. Payments: separate table, or paid_on on invoices?
    A: seperate table

---

## Approved decisions: VAT treatment (D1-D4)

**D1. What a line stores.** `vat_rate` is a NOT NULL text code in
('23','8','5','0','np'). Rate 0 or np means vat_amount = 0.
Why: 0% is taxed and np is outside Polish VAT, so they are different values.
NOT NULL makes "forgot to pick a rate" impossible.
Rejected: NULL for np (looks like an unfilled draft line); 0 for np (erases a legal difference).

**D1. What a line stores:** `vat_rate`is NOT NULL because it should be one of the values ('23', '8', '5', '0', 'np') so that a rate 0 or np both gives `vat_amount` = 0 because a 0% is still taxed but np is outside POLISH vat. We chose NOT NULL because we want the database -by design- to throw an error if forgot to pick a rate. and to avoid inconsistency, 0 and np are different codes that both produce a zero VAT amount. 

**D2. VAT treatment lives on the invoice.** `invoices.vat_treatment` in
('domestic','eu_reverse_charge'). The service checks all rules at issue, before
assigning a number. A CHECK on the invoice row is the safety net: once issued,
reverse charge needs buyer_tax_id, a non-PL buyer country, and total_vat = 0.
Drafts get UI hints only.
Rejected: a CHECK across lines and invoice (SQL can't do it without triggers);
validating drafts; VIES lookup (stretch goal).

**D2. VAT treatment lives on the invoices.** `invoices.vat_treatment`is one of two values ('domestic'==> which is also the default value/Poland, 'eu_reverse_charge'). To avoid CHECK across lines and invoices (Using SQL triggers) or validating drafts and VIES lookup we used a CHECK on the invoice row: once issued while the primary check is at service so this is only a safety net, reverse charge needs buyer_tax_id, a non-PL buyer country and a total_vat = 0. Drafts get UI hints only. buyer_country_code <> 'PL' doesn't prove the buyer is in the EU, so the service must check an EU list

**D3. Guarding against regret.** Totals come from the lines. The treatment is
a rule, not where the numbers are stored. Codes are text + CHECK, not ENUM.
Mixed invoices or np I later = relax one check or add one code.
Rejected: Postgres ENUM (values can't be removed).

**D3. Guarding against regret.** Total is checked in the invoice_lines. np should be np_ii to avoid changing renaming codes on issues rows. We check the treatment against two defined values. Each country code is defined as a text + a regex check. We rejected ENUM instead in favore of text because ENUMs cannot be removed later.

**D4. Active VAT payers only in v1.** Documented in product.md and the README.
No vat_status column: nothing reads it today; adding it later is one migration.
Cost: zw freelancers can't use v1.
**D4. Active VAT payers only in v1.** Freelancers are VAT-exempt (zw) freelancers can't use v1, and only active VAT payers can.