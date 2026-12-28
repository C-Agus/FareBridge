# CLAUDE.md: FareBridge

## What this is
A web app that plans trips across independent transit operators in one small (fictional) town,
sells **one ticket for the whole trip**, and **splits the fare among the operators** in an
append-only ledger. It began as a CEN4020 Software Engineering project at Florida State University
(where the requirements backlog was produced) and is now developed as a portfolio project. It's built by an AI coding agent under human review:
the owner (`C-Agus`) decides scope, reviews every PR and merges.

## Stack
- `client/`: React + TypeScript (responsive web; rider app, operator portal, admin)
  Built with Vite, tested with Vitest, served by nginx, which forwards `/api` to the API
- `api/`: Java 21 + Spring Boot REST API, built with Maven (`./mvnw`)
- PostgreSQL 17, with Flyway migrations applied on API startup (FND-02)
- Whole stack runs locally with `docker compose up --build` (FND-01)
- GitHub Actions runs four jobs on every PR and on `main`: `api`, `client`, `backlog`, `smoke` (FND-03)

## Current state
Slice S0 is done: local stack (FND-01), migrations (FND-02), CI (FND-03) and the PR process (FND-04).
Slice S1 is done: the rider's home page finds stops and direct trips (PLN-01 to PLN-03, PLN-05, PLN-06, NFR-07,
NFR-09) in a stored network (NET-01 to NET-05), and `docker compose up` loads a demo town (NET-06, `DemoNetwork`).
Endpoints: `GET /api/stops`, `GET /api/itineraries`. Transfers come with PLN-04 (S3).
Slice S2a is done (D23 to D26): accounts, sessions and roles in the API: `POST /api/accounts` and
`POST`, `GET` and `DELETE /api/session`, the limits on guesses (`SignInLimiter`) and sessions (`Role`), the screens `/register`, `/sign-in` and `/account`,
and HTTPS (`ALLOW_HTTP`).
S2b is in progress (D27 to D31): the API has checkout and mock payment, `GET /api/checkout` and `POST /api/bookings`, for
riders only (SET-01, BKG-01 to BKG-04), the ticket, `GET /api/bookings/{reference}` (BKG-05), and the screens `/checkout` and `/tickets/:reference` (D31).
My trips (BKG-06) is still to come.
Each stop has its own time zone (D21, D22). The demo town has only one, so tests cover trips across zones.
Slices are built in order: S0 → S1 → S2a → S2b → S2c → S3 → S4 → S5 (S2 was split in D9); MVP = S0 through S3. Build S2c right after S2b: until S2c lands, confirmed
bookings have no ledger entries.

## Repository map
| Path | Contents |
|---|---|
| `client/`, `api/` | Web client and REST API |
| `api/src/main/resources/db/migration/` | Flyway migrations, `V<n>__<name>.sql`. **Never edit a merged one**; add the next number |
| `docker-compose.yml` | Local stack: `web` (3000), `api` (8080), `db` (5432) |
| `tools/smoke_test.py` | Starts the stack in Docker and checks it end to end |
| `.github/workflows/ci.yml` | CI. Its job names are required checks in the `protect main` ruleset, so don't rename them |
| `CONTRIBUTING.md`, `.github/pull_request_template.md` | The PR process and the headings every PR body uses |
| `backlog/requirements.yaml` | **Single source of truth** for requirements (IDs like `SET-04`) |
| `tools/build_backlog.py` | Validates the YAML and generates the docs and CSV |
| `docs/backlog.md`, `docs/dependencies.md`, `backlog/backlog.csv` | **Generated. Never hand-edit** |
| `docs/elicitation.md` | Scope, stakeholders, assumptions, open questions (Q1–Q10), glossary |
| `docs/decisions.md` | Decision log; add new entries as the next D-number |
| `docs/wireframes/` | Early UI sketches (HTML + PNG) |
| `docs/screenshots/` | Screenshots of the running app, used in the README |
| `prompts/` | Prompts used to produce the backlog |

## Tests
```bash
docker compose up -d --wait db && (cd api && ./mvnw verify)     # API, against real PostgreSQL
(cd client && npm ci && npm run lint && npm run typecheck && npm test && npm run build)
(cd client && npx playwright install chromium && npm run test:browser)   # accessibility and layout, stubbed API
python tools/smoke_test.py                                      # whole stack in Docker
```
API tests that need a database use `TestDatabase`, which creates a temporary one. They start empty: the demo town
loads only with `farebridge.load-demo-network` on (D16).

## API conventions
- Data access is plain SQL through Spring's `JdbcClient`. No JPA/Hibernate (D13).
- Enforce rules in PostgreSQL where a constraint can express them, with named constraints, and check them in
  Java too, so that bad input gives a `ValidationException` instead of a raw SQL error. Test both.
- Money columns are `bigint`, named `<what>_cents`, in a table with a `currency text NOT NULL` column that a named
  `CHECK` limits to USD (D15). `MoneyColumnsTest` checks this on the migrated schema, and also fails for any
  floating-point, `numeric` or `money` column that isn't on its list of columns that aren't money. In Java and
  JSON, use `Money`.

- Errors are always `ApiError`: a `code` and a `message` (NFR-09). For bad input to an endpoint, throw
  `BadRequestException`; its message reaches the client. Anything unexpected becomes a 500 without details, which are
  in the log. For another status, throw `RequestRefusedException`. A `ValidationException` becomes a 400 that lists every problem.
- Every endpoint needs a session unless `SecurityConfig` lists it as public (NFR-02). `EndpointSecurityTest` has its own copy
  of that list, and calls every endpoint without a session and with a forged request. `/api/operator/**` and `/api/admin/**`
  are only for their roles (ACC-03). Get the user with `@AuthenticationPrincipal User`. A `GET` must never change data,
  because only other methods are protected against forged requests (NFR-12).
- A 401 is `NOT_SIGNED_IN` without a session ID, and `SESSION_EXPIRED` with one that no longer works (NFR-11).
  Changing a user's role ends their session (D24).
- Plain HTTP is refused unless `ALLOW_HTTP=true`, as in `docker-compose.yml` (NFR-13, D26). Set it to run the API without Docker.
  `ApiTest` sends every request as if it came over HTTPS.
- A record that holds a password overrides `toString` without it: Spring logs request bodies when debugging (NFR-01).
- The API never asks its own clock what "now" is: it runs in UTC, and times are local to a stop (D19, D21).
  The exceptions compare exact moments: the limits on sessions and guesses (D24), and at checkout, whether a trip has left
  (BKG-01, BKG-02, D21), and the age of an interrupted payment (D30). Tests let time pass by moving stored times back.
- Stored trip minutes start in the time zone of the route's first stop, and then count real minutes (NET-04). Only
  `TripStart` turns them into real times. Don't do it in SQL: PostgreSQL has another rule for the hour that clocks repeat (D22).
- A time in JSON is local to its own stop and has its offset, such as `2027-01-04T09:05:00-05:00`. Compare moments, not
  local times. `PLATFORM_TIME_ZONE` only decides dates that belong to no stop, such as the day a commission rate starts
  (SET-01, D21).
- A booking keeps copies of fares, times and the commission rate (BKG-03, D28). Never read today's fare, timetable or rate
  for something already sold. A client names a ride by its `RideId`, and `Itineraries` looks it up again: never accept a
  price or a time from a client.
- A commission rate is in basis points, a whole number: 1000 is 10%. Only `CommissionRate.feeOn` calculates a fee (D29).
- `CheckoutService.pay` saves the booking as `PENDING`, charges, and then confirms it with its payment (BKG-04, D30). A `PENDING`
  booking isn't sold: every other query must skip it. What must be saved with a sale, such as its ledger entries (NFR-04), belongs in
  `BookingRepository.confirm`. Never call `PaymentProvider` inside a transaction, and never say that nothing was charged unless
  the provider said so. `UnfinishedPayments` finishes what was interrupted. Never store or log anything about a card.
- Endpoint tests extend `ApiTest`, which sends real HTTP requests. `signedIn(role)` gives a `TestBrowser` with a session.

## Client conventions
- Every request goes through `api.ts`, which checks the shape of the reply and throws an `ApiFailure` with a message for
  the rider. The API's own message is shown only if the reply is an `ApiError`.
- Dates and times on the clock at a stop stay text (`localTime.ts`). Never use a `Date` in the device's time zone. "Now" is
  the device's clock in the time zone of the origin (PLN-01). Travel time is the difference between two of the API's times
  with their offsets, never between two local times. Money is formatted by
  `formatMoney`, without floating point.
- Pages are routes in `App.tsx` (React Router). Each one sets its title with `usePageTitle` and has one `<h2 tabIndex={-1}>`, which
  gets the focus after a change of page (`useFocusOnNewPage`). Anything else that removes what has the focus calls
  `releaseFocus` first, or Orca says nothing (D25).
- `useSession` knows who is signed in, but a session can end at any time. A page that needs an account is an
  `AccountData`, which asks the API again, and sends a guest to `/sign-in` with a `SignInRequest` and back (NFR-11).
- Draw rides with `rides.tsx`, which also has the sentence for screen readers and names the time zones if they differ.
- Get a checkout ID from `checkoutIdFor`, which keeps it for a retry after a reload (BKG-04). After a payment without a clear
  answer, never say that nothing was charged (D30, D31).
- Show a request that failed with `Failure`, which takes the focus.
- Plain CSS in `styles.css`, with the colours as variables.
- For screen readers: say "(required)" in the label, announce changes with `aria-live="polite"` and not `role="status"`
  (Orca reads an empty one as "statusbar"), give a drawing `aria-hidden` and a sentence beside it (D20),
  and don't put an error in `aria-describedby`, which Orca reads twice: use the label (`FieldLabel`), or for a date or time
  a live region above it, `WhenError` (D22).
- Every screen and each of its states gets a check in `browser/` (NFR-07): an axe scan, the 360-pixel width, and the
  main task with only the keyboard. Behaviour is tested in `src/` with Vitest.

## Backlog tooling
```bash
pip install pyyaml
python tools/build_backlog.py          # validate + regenerate
python tools/build_backlog.py --check  # validate only; fails if generated docs are stale
```
The validator rejects unknown/self dependencies, cycles, depending on a later slice, and a Must
depending on a lower priority. Requirement changes are change requests: edit the YAML,
regenerate, and log the reason in `docs/decisions.md`.

A requirement is **done** when each of its Given/When/Then acceptance criteria has a passing
automated test. Name or comment tests with the requirement ID they cover. The one exception is NFR-07's screen
reader check, which a person does and the PR records (D18).

## Workflow
- Every change starts from a GitHub issue.
- Work on a branch named `<issue#>_<short_name>`. **Never commit or push to `main`, and never merge.**
- Commit messages: imperative subject, requirement IDs, ending `- closes #N` or `- part of #N`.
  A `Co-Authored-By` trailer for the agent is welcome.
- Run the tests before pushing. Open a PR that links the issue, lists requirement IDs, maps each
  acceptance criterion to its test, says how it was tested, and flags anything touching money,
  auth or the schema. Label it `ai-generated`.
- One requirement or a small group from the same slice per PR.
- Open questions in `docs/elicitation.md` belong to the owner. Ask; don't assume.
- No secrets or `.env` files in commits; use environment variables and `.env.example`.
- Keep this file current when the architecture, conventions or roadmap change.

## Money rules (non-negotiable; reviewed hardest)
- Integer cents plus a currency code in the DB, API JSON and client. No floating point (NFR-03).
- Commission rate stored with an effective date (initially 10%); the rate in force at booking time applies (SET-01).
- Commission is per leg, whole cents, **rounded half up**; the platform gets the sum of the per-leg
  commissions; each booking's entries sum **exactly** to the charge (SET-04).
  Example: legs $2.00 (A) + $1.50 (B) → A $1.80, B $1.35, platform $0.35. A $1.25 leg → fee $0.13.
- Ledger is append-only: no UPDATE or DELETE, even as the app DB user; corrections are reversal entries (NFR-05, SET-05).
- Booking, payment and ledger entries commit in one transaction (NFR-04); checkout is idempotent (BKG-04).
- Payments go through a mock provider only.
- ≥80% line coverage on fare, split and settlement code, enforced in CI (NFR-08).

## Explaining changes
For schema, ledger/settlement and authentication changes, explain the **why** in the PR, not just
the what. Keep PR summaries concise, say exactly what changed, and make no changes beyond the issue.
