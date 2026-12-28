# FareBridge

One app that plans trips across independent transit operators, sells a single ticket for the
whole trip, and splits the fare among the operators whose services the rider used, in an
append-only ledger that reconciles to the cent.

**Status:** requirements and design are done (67 requirements in thin, end-to-end slices).
Slice S0 is done: the three tiers run together locally, the API applies its database migrations, and
CI checks every pull request. Slice S1 is done: riders can [search for direct trips](#try-a-trip-search) in a
[demo town](#demo-town), with times, operator and fare. Each stop
has its own time zone, so a trip can cross from one into another. Slice S2a is done: riders can
[create an account and sign in](#try-an-account). In slice S2b, they can also
[book a trip with a test payment](#try-booking-a-trip). Built with an AI coding agent (Claude) under human review: every change is an issue, a branch and
a pull request that the owner reviews and merges (see [CONTRIBUTING.md](CONTRIBUTING.md)).

**Origin:** FareBridge began as a CEN4020 Software Engineering project at Florida State University
(Fall 2026), where the requirements backlog in this repository was produced. It continues here as
a personal portfolio project.

## The problem

Getting around a town often means using several independent providers — a city bus, a private
shuttle, a demand-response van — each with its own schedule, app and ticket. A trip that needs two
of them means planning the transfer by hand and paying twice. This platform puts them in one place:
search once, pay once, and let the platform pay each operator its share.

## Run locally

You need Docker (Docker Desktop on Windows or macOS). From the repository root, on any system:

```bash
docker compose up --build
```

Then open <http://localhost:3000>. The bottom of the page shows **API status: UP**. If you open it while the API is
still starting, it says that the API is unavailable; reload after a few seconds.

| Address | What |
|---|---|
| <http://localhost:3000> | Web client |
| <http://localhost:8080/api/health> | API health |
| `localhost:5432` | PostgreSQL (database, user and password: `farebridge`) |

Stop with `Ctrl+C`. `docker compose down` removes the containers and keeps the data; add `--volumes` to
delete the data too. If a port is taken, copy `.env.example` to `.env` and change it there.

The local stack uses plain HTTP, because `docker-compose.yml` sets `ALLOW_HTTP=true`. Without that setting, or with `false`, the app
only works over HTTPS, behind a proxy that has a certificate and sends `X-Forwarded-Proto`, as hosting platforms do.

### Demo town

`docker compose up` loads Willowbend, a small fictional town, for the trip search. The demo
trip is **Home to Clinic**. No operator runs the whole way, so it needs a transfer, which the search can't
plan yet: for example the bus from Home at 9:05, reaching Transfer Stop at 9:20, then the shuttle at 9:26, reaching
the clinic at 9:39, for $3.50.

| Operator | Mode | Route (both directions) | Fare per leg | Departures, Monday to Friday | Departures, weekends |
|---|---|---|---|---|---|
| Willowbend Bus | Bus | Home, Transfer Stop, Campus | $2.00 | every 30 min, 6:05 to 22:21 | hourly, 7:05 to 21:51 |
| Pebble Shuttle | Shuttle | Transfer Stop, Library, Clinic | $1.50 | every 30 min, 6:15 to 22:26 | hourly, 7:26 to 21:45 |
| Lantern Van | Van | Campus, Riverside, Clinic | $1.25 | hourly, 6:40 to 22:10 | every 2 hours, 7:40 to 21:40 |

The data is in [`DemoNetwork.java`](api/src/main/java/com/farebridge/network/DemoNetwork.java).

It loads when the API starts, and **only if the database has no operators, stops or routes**. An existing
database volume without any gets the town the next time you run `docker compose up --build`. **If you ran the
demo town before its stops had descriptions, your database keeps the old stops, without them.** To get the new
ones, or if you changed `DemoNetwork.java`, start again with an empty database. **`--volumes` deletes all the
data in your local database:**

```bash
docker compose down --volumes
docker compose up --build
```

To start without the town, copy `.env.example` to `.env` and set `LOAD_DEMO_NETWORK=false` there. Outside
Docker Compose the setting is off unless you set `LOAD_DEMO_NETWORK=true`.

### Try a trip search

With the stack running and the demo town loaded, open <http://localhost:3000>:

1. In **From**, type `ho` and pick **Home**. In **To**, type `ca` and pick **Campus**. A stop has to be picked from the
   suggestions; typed text alone is not enough.
2. Choose **Leave at**, a Monday to Friday, and 9:00 AM. **Leave now** also works, but at night there may be no trips.
3. Press **Find trips**. You should see six buses, the first from 9:05 to 9:32, for $2.00 each.

<img src="docs/screenshots/desktop-results.png" alt="Six direct trips from Home to Campus, beside the search form" width="720">

The search finds direct trips that leave within three hours. **Home to Clinic finds none, at any time**, because it needs
a transfer, which comes with slice S3.

"Now" and "today" are those of the stop you leave from, wherever you are. Each time is local to its own stop, and names its
time zone if a trip crosses into another one. The whole demo town is in `America/New_York`, so you won't see that there.

The page uses the API, whose answers also open in a browser. The stop IDs are the ones a new database gets: Home 1,
Transfer Stop 2, Campus 3, Library 4, Clinic 5, Riverside 6.

| Address | What it answers |
|---|---|
| <http://localhost:3000/api/stops?name=li> | Stops with "li" in their name: Library, which starts with it, then Clinic |
| <http://localhost:3000/api/itineraries?from=1&to=3&date=2027-01-04&time=09:00> | Home to Campus on a Monday: six buses |
| <http://localhost:3000/api/itineraries?from=1&to=5&date=2027-01-04&time=09:00> | Home to Clinic: an empty list |
| <http://localhost:3000/api/itineraries?from=1&to=1&date=2027-01-04&time=09:00> | An error: the same stop twice |

An itinerary is a list of legs with the fare of each and a total. `window` is the three hours that were searched. Times are
local to their stop, with the offset from UTC: `2027-01-04T09:05:00-05:00` is 9:05 in New York. Money is in whole cents:
`{"cents":200,"currency":"USD"}` is $2.00. Errors have two fields, a `code` and a `message`.
Any other address answers `NOT_SIGNED_IN` until you sign in, even one that doesn't exist.

### Try an account

With the stack running, open <http://localhost:3000>:

1. Choose **Create account** and fill in the form. Any address works, such as `you@example.com`, because no email is sent. The
   password needs 12 to 128 characters.
2. You are signed in, and back at the trip search. **Your account** shows your name, email and account type.
3. Choose **Sign out**, then **Sign in** with the same address and password.

<img src="docs/screenshots/desktop-register.png" alt="The form to create an account, with a name, email and password" width="720">

After 10 wrong passwords in 15 minutes, an address has to wait. A rider's session ends after 7 days without use, or after 30 days.

### Try booking a trip

With the demo town loaded:

1. Search for a trip that hasn't left yet, as above, and choose **Book**. If you aren't signed in, you sign in or create an account
   first, and are then back at the same trip.
2. **Review and pay** shows the trip and who gets the money: of $2.00, the bus company gets $1.80 and FareBridge $0.20.
3. Pick **Test card that is declined** and press **Pay $2.00**. You see why nothing was booked, and can try again.
4. Pick **Test card that works** and pay. You get a ticket with a booking reference.

<img src="docs/screenshots/desktop-checkout.png" alt="Checkout: the trip, how the fare is shared, and two test cards to pay with" width="720">

<img src="docs/screenshots/phone-ticket.png" alt="A ticket on a phone, with the booking reference, the trip and the total paid" width="300">

No real money moves, and the app never asks for a card number.

### Tests

Every pull request runs all of these in [GitHub Actions](.github/workflows/ci.yml). To run them yourself:

| What | Command | Needs |
|---|---|---|
| Whole stack | `python tools/smoke_test.py` (`python3` on some Linux systems) | Docker, Python 3.9+ |
| API | `docker compose up -d --wait db`, then in `api/`: `./mvnw verify` (Windows: `.\mvnw.cmd verify`) | Docker, JDK 21 |
| Client | in `client/`: `npm ci`, `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | Node 22.22+ or 24.15+ |
| Client in a browser | in `client/`: `npm ci`, `npx playwright install chromium` (once), `npm run test:browser` | Node as above |

The API tests create their own temporary databases and never touch the development one. If you changed
`DB_PORT` or `DB_PASSWORD`, set `TEST_DB_SERVER` (such as `jdbc:postgresql://localhost:5433/`) or
`DB_PASSWORD` in your shell for them.

## Stack

| Tier | Technology | Responsibility |
|---|---|---|
| Client | React + TypeScript | Rider app (search, checkout, tickets), operator portal, admin views |
| API | Java + Spring Boot | Authentication and roles, trip planning, booking, fare calculation, revenue split, settlement |
| Database | PostgreSQL | Operators, stops, routes, schedules, fares, bookings, payments, ledger, settlements |

## Backlog at a glance

67 requirements after nine elicitation passes, organised into **thin slices**: increments that
each work end to end through all three tiers and can be demoed.

```mermaid
flowchart LR
  S0["S0 Walking skeleton"] --> S1["S1 Find a trip"]
  S1 --> S2a["S2a Accounts<br/>and roles"]
  S2a --> S2b["S2b Book and pay<br/>(mock)"]
  S2b --> S2c["S2c Ledger"]
  S2c --> S3["S3 Multi-operator trip<br/>with revenue split"]
  S3 --> S4["S4 Operator<br/>self-service"]
  S4 --> S5["S5 Settlement and<br/>administration"]
  classDef mvp stroke-width:3px
  class S0,S1,S2a,S2b,S2c,S3 mvp
```

**MVP = S0–S3** (thick borders): a rider can find, book and pay for a trip that transfers between
two operators, and the fare is split between them in the ledger.

Each requirement is tagged with type (functional, non-functional with category, or constraint),
MoSCoW priority, slice, epic, actor, source stakeholder, layers touched, size, dependencies, and
Given/When/Then acceptance criteria that will become automated tests, except a screen reader check that a
person does (NFR-07).

## What's in this repository

| Path | Contents |
|---|---|
| [`client/`](client/) | Web client: React + TypeScript, built with Vite, served by nginx |
| [`api/`](api/) | REST API: Java 21 + Spring Boot, built with Maven |
| [`api/src/main/resources/db/migration/`](api/src/main/resources/db/migration/) | Database migrations (Flyway) |
| [`docker-compose.yml`](docker-compose.yml) | Runs the client, API and PostgreSQL together |
| [`tools/smoke_test.py`](tools/smoke_test.py) | Starts the whole stack in Docker and checks it |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | How a change gets from issue to `main`: pull requests, checks and review |
| [`docs/backlog.md`](docs/backlog.md) | The backlog: every requirement with its metadata, grouped by slice |
| [`docs/dependencies.md`](docs/dependencies.md) | Dependency graphs between slices and between requirements, critical path, build order |
| [`docs/elicitation.md`](docs/elicitation.md) | Problem, stakeholders, business processes, scope, assumptions, open questions, glossary |
| [`docs/decisions.md`](docs/decisions.md) | Decision log |
| [`backlog/requirements.yaml`](backlog/requirements.yaml) | Source of truth for the backlog |
| [`backlog/backlog.csv`](backlog/backlog.csv) | Flat export of the backlog |
| [`tools/build_backlog.py`](tools/build_backlog.py) | Validates the backlog and generates the docs and CSV |
| [`docs/screenshots/`](docs/screenshots/) | The app as it looks now |
| [`docs/wireframes/`](docs/wireframes/) | Early UI sketches from elicitation |
| [`prompts/`](prompts/) | The LLM used and the prompts that produced this backlog |

## How the backlog was produced

The backlog was produced with a large language model (Claude, by Anthropic), directed and reviewed
by the author, who acted as product owner and client proxy. This is the working model for the
whole project: AI does most of the drafting and coding, and a person reviews, decides and is
accountable for what is merged. The prompts are in [`prompts/`](prompts/).

## Regenerating the backlog documents

Edit `backlog/requirements.yaml`, then:

```bash
pip install pyyaml
python tools/build_backlog.py          # validate and regenerate
python tools/build_backlog.py --check  # validate only; fails if the docs are out of date
```

Validation fails if a requirement depends on an unknown ID, on itself, or on a requirement in a
later slice; if the dependencies form a cycle; or if a *Must* depends on a lower priority.
