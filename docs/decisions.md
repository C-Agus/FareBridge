# Decision log

Short records of decisions that shape the project, newest last. Each entry says what was decided,
why, and what it costs.

## D1 — Stack: React + TypeScript, Spring Boot, PostgreSQL

*2026-10-07.* **Decided:** a React (TypeScript) client, a Java Spring Boot REST API and a PostgreSQL
database. **Why:** the product needs several user types, relational data and server-side money
logic; Postgres is the most-used database among professional developers and React the most-used
front-end framework (Stack Overflow Developer Survey 2025); Java with Spring Boot is a standard
back-end choice in banking and enterprise. **Cost:** three technologies to learn at once; mitigated
by AI-assisted development and by building in thin slices.

## D2 — Build in thin, end-to-end slices

*2026-10-09.* **Decided:** organise the backlog into slices S0–S5, each runnable through all three
tiers, with S0–S3 as the MVP. **Why:** with AI writing most of the code, the main risk is parts
that each look right but don't fit together; building end to end early exposes those mismatches
while they are cheap to fix. **Cost:** some features (e.g. operator self-service) wait for later
slices and are covered by seed data until then.

## D3 — MoSCoW priorities, and a Must never depends on a lower priority

*2026-10-09.* **Decided:** prioritise with Must, Should, Could and Won't, and enforce that a *Must*
requirement's dependencies are also *Must*. **Why:** keeps the MVP self-contained, so cutting
Should and Could items can never break it.

## D4 — Revenue model for pass 1: 10% commission per booking

*2026-10-09.* **Decided:** assume a configurable commission, initially 10%, taken per leg.

**Alternatives considered** (all four were listed in Assignment 1):

| Model | Why not first |
|---|---|
| **Commission per booking** (chosen) | The platform earns only when it delivers a trip, it earns from the first booking even at small-town scale, the fee is shown to riders at checkout, and it exercises the revenue split that is the core of the product. |
| **Advertising** | Needs a large audience to earn meaningfully, which a small town doesn't have; adds user tracking and privacy concerns; clutters an app meant to be accessible to everyone. |
| **Rider subscription** | An up-front monthly cost is a barrier for the riders the platform most wants to help; and splitting a flat fee among operators needs usage-based allocation, which is harder than splitting a per-trip fare. |
| **Licensing to transit agencies** | Needs a real agency customer and contract; a later business-to-business option. |

**Can it change?** Yes. The rate is configurable (SET-01, ADM-03), and the ledger records each
entry's type, so other revenue (a subscription fee, ad revenue) can be added as new entry types
without changing how existing entries work. Moving to another model, or a hybrid, would go through
a change request and become a new epic in a later elicitation pass. **Open:** Q1 and Q2 in
[elicitation.md](elicitation.md).

## D5 — Append-only ledger in integer cents

*2026-10-09.* **Decided:** ledger entries are never updated or deleted, money is stored as integer
cents, and booking, payment and ledger entries commit in one transaction (NFR-03, NFR-04, NFR-05).
**Why:** these are the standard safeguards for financial records; they make the money flow
auditable and reconcilable to the cent.

## D6 — Backlog stored as data, documents generated

*2026-10-09.* **Decided:** `backlog/requirements.yaml` is the single source of truth;
`tools/build_backlog.py` validates it and generates `docs/backlog.md`, `docs/dependencies.md` and
`backlog/backlog.csv`. **Why:** dependency mistakes (unknown IDs, cycles, depending on a later
slice) are caught automatically instead of by eye, and the CSV can later be imported into GitHub
Issues or a project board.

## D7 — AI-driven, human-reviewed workflow

*2026-12-21.* **Decided:** every change starts from a GitHub issue and is made on a branch named
`<issue#>_<short_name>` by the AI agent, which opens a pull request labelled `ai-generated` that
links the issue, lists requirement IDs and maps each acceptance criterion to its test. The agent
never pushes to `main` and never merges; the owner reviews and merges. `main` is protected by a
ruleset. **Why:** this is how teams use coding agents in practice; the review step is where human
judgment matters, and it leaves a clear trail of issue → PR → review → merge (FND-04).

## D8 — Continue as a portfolio project named FareBridge

*2026-12-21.* **Decided:** the course has ended; the project continues as a public portfolio
project named **FareBridge**, in a new repository. The original course repository stays as a
private, unchanged archive, and this repository starts from its backlog, documentation and
wireframes. **Consequence:** constraint C3 (MVP demoable within the Fall 2026 term) no longer
applies and will be retired through a change request.

## D9 — Split slice S2 into three, and replace constraint C3 with a portfolio goal

*2026-12-21.* **Decided:** slice S2 (16 requirements) becomes three slices, built in this order:

| Slice | Requirements |
|---|---|
| **S2a** Accounts and roles | NFR-01, ACC-01, ACC-02, ACC-03, NFR-02 |
| **S2b** Book and pay (mock) | BKG-03, SET-01, BKG-01, BKG-02, BKG-04, BKG-05, BKG-06 |
| **S2c** Ledger | SET-02, NFR-04, NFR-05, NFR-08 |

S3 now depends on S2c, and the MVP is still S0–S3. Only the slice of each requirement changes, not
its text, priority or dependencies. Constraint C3 (MVP demoable within the Fall 2026 term) is
retired and replaced by portfolio goal G1 in [elicitation.md](elicitation.md).

**Why:** authentication, checkout and the ledger are the parts where a mistake costs most.
Separate slices keep pull requests small and let each part be reviewed on its own, so errors are
less likely to slip through. C3 was a course deadline, and the course has ended (D8).
**Cost:** between S2b and S2c, confirmed bookings have no ledger entries. To limit that, S2c is
built right after S2b, and it moves booking confirmation into the single transaction that NFR-04
requires. The CI coverage gate for money logic (NFR-08) also arrives in S2c, so the commission code
in S2b (SET-01, BKG-01) needs its coverage checked in review. S2c has no UI requirements of its own,
an exception to D2: it is exercised through the S2b checkout.

## D10 — Repository layout and local stack

*2026-12-21.* **Decided:** the client lives in `client/` and the API in `api/`, both at the repository
root, and `docker compose up --build` starts them with PostgreSQL (FND-01). The API uses Java 21 and
Maven. The client is built with Vite and served by nginx, which also forwards `/api` to the API.
The health check is Spring Boot's own, moved to `/api/health`. **Why:** with one address for the page
and the API, the browser needs no cross-origin (CORS) rules, which also keeps sign-in simpler later.
nginx looks the API up on each request, so the page still loads and says so when the API is down.
**Cost:** the image build skips the API tests, because they need a database; they run separately.

## D11 — Flyway migrations written in plain SQL

*2026-12-21.* **Decided:** Flyway applies the scripts in `api/src/main/resources/db/migration` when the
API starts (FND-02). A merged migration is never edited; a change is a new, higher-numbered script.
**Why:** the schema is reviewed as the exact SQL that runs, and PostgreSQL features the ledger will
rely on, such as constraints and permissions, are written directly instead of generated from Java
classes. Flyway stores a checksum of each applied script and stops the API if one was changed
afterwards, so every database has the same history. **Cost:** the free edition has no automatic undo,
so a mistake is fixed by a new migration. The API also connects as the owner of the schema for now.
Making the ledger append-only for the app's own database user (NFR-05, slice S2c) will need a
separate, less privileged user, because an owner can always give itself permissions back.

## D12 — CI checks and the pull request process

*2026-12-22.* **Decided:** GitHub Actions runs four separate jobs on pull requests to `main` and on
pushes to it (FND-03): `api`, `client`, `backlog` (the backlog is valid and its generated documents
are current) and `smoke` (the whole stack starts in Docker). The `protect main` ruleset
requires all four. The process is written down in [CONTRIBUTING.md](../CONTRIBUTING.md) with a
pull request template (FND-04). **Why:** separate jobs run in parallel and show at once what broke.
The smoke test catches faults between the tiers, such as a broken image or proxy rule, that neither
test suite can see. The client is linted with Oxlint because typescript-eslint does not support
TypeScript 7 yet. **Cost:** the PostgreSQL version is set in both `ci.yml` and `docker-compose.yml`.
CI runs on Linux only, so Windows and macOS are checked by hand. Pull requests are opened under the
owner's account, which GitHub does not let approve them, so the owner's merge is the recorded
approval. The label and the link to a prompt or decision are checked in review, not by CI.

## D13 — Network data: plain SQL access, one mode per route, stops identified by position

*2026-12-22.* **Decided**, for operators, stops and routes (NET-01, NET-02, NET-03):

- **Data access is plain SQL through Spring's `JdbcClient`**, with no JPA or Hibernate. **Why:** the SQL
  that runs is the SQL that gets reviewed, as with the migrations (D11), and the ledger will need exact
  control over its statements and transactions. **Cost:** rows are mapped to Java objects by hand.
- **Each route has exactly one mode, which must be one of its operator's modes.** This is a change request
  to NET-03. **Why:** PLN-03 shows a mode for each trip, and an operator can have several. The foreign key
  covers operator and mode together, so PostgreSQL enforces it. **Cost:** an operator that runs one route
  with two modes needs two routes.
- **The modes are a fixed list: bus, shuttle, van.** **Why:** it covers the demo town. **Cost:** a new mode
  needs a migration and a code change.
- **A route may return to a stop (a loop), but not visit it twice in a row**, also added to NET-03. Each
  place on a route is identified by its position, not its stop. **Why:** on a loop the stop alone is
  ambiguous, and NET-04 will attach stop times to positions. **Cost:** PostgreSQL enforces the rule with an
  exclusion constraint, which is less familiar than a `CHECK` and needs the bundled `btree_gist` extension.
- **Which operators serve a stop is derived from routes, not stored.** **Why:** a stored copy could
  disagree with the routes. **Cost:** finding them takes a join.

Rules are enforced in PostgreSQL where a constraint can express them, and in Java too, for clear messages.
Three are only in Java, because an ordinary constraint can't express them: an operator has at least one
mode, a route has at least two stops, and positions have no gaps. A trigger could enforce them but would
hide logic in the database, so SQL that bypasses the API can break these three. The repeat rule compares
neighbouring positions, so it relies on there being no gaps. Java is also slightly stricter about names
made only of unusual whitespace.

## D14 — Scheduled trips: minutes after midnight, one time per stop, order enforced by the database

*2026-12-22.* **Decided**, for scheduled trips (NET-04). The first two points are a change request to NET-04:

- **Trips may run past midnight.** Each time is stored as whole minutes after midnight of the day the trip
  starts, so 00:10 the next day is 1450, and the running days refer to the day the trip starts. **Why:** times
  keep increasing along the route, so comparing and subtracting them needs no special case at midnight.
  A trip must therefore start between minute 0 and minute 1439. **Cost:** 1450 has to be turned into 00:10
  for display, and a search just after midnight must also look at the previous day's trips (PLN-03).
- **One time per stop**, which is the arrival time at the last stop. **Why:** it is simpler, and nothing in the
  backlog needs waiting times. **Cost:** a vehicle that waits at a stop can't be described.
- **Times are local to the town, with no time zones.** **Why:** there is one town (A1). **Cost:** on the nights
  when clocks change, times after the change can be an hour off.
- **No calendar exceptions**, such as holidays or one-off cancellations. **Cost:** a trip is offered on every
  date that falls on one of its running days.
- **Running days are seven yes/no columns.** **Why:** a row can't hold an unknown or repeated day, and one
  `CHECK` enforces that there is at least one. A separate table of days couldn't enforce that. **Cost:**
  looking up a weekday means picking a column.
- **Stop times attach to (route, position)**, not to a stop (D13). Each also stores its trip's route, and two
  foreign keys share that column, so PostgreSQL guarantees that the position is on the trip's own route.

**"Strictly increasing" can be enforced by PostgreSQL.** A `CHECK` sees only one row, so each stop time also
stores the time at the previous position. A `CHECK` compares the two, and a foreign key from the table to
itself keeps the copy equal to the original. The same key means that no position can be skipped. **Why:**
bookings and searches will rely on this order, and it holds even for SQL that bypasses the API. **Cost:** two
extra columns (one of them generated) and an extra unique index. Changing one time of a saved trip also means
changing the next row in the same statement, which OPS-04 will have to handle.

**"Every position has a time" is only partly enforced by PostgreSQL**, so Java enforces it. The database
rejects gaps, but not times missing from the end of the route, or a trip with none at all: a constraint
rejects rows that are wrong, not rows that are absent. A trigger could, but would hide logic in the database
(D13).

## D15 — Money and fares: bigint cents with a currency, one fare per operator per date

*2026-12-22.* **Decided**, for money (NFR-03) and operator fares (NET-05). The first five points are the
owner's rules, the rest is the design:

- **USD only (A3), but the currency code is always stored and returned with the amount.** **Why:** an amount
  always says what it is, and a second currency would not mean guessing about old rows. **Cost:** a column that
  holds the same value in every row for now.
- **A fare of zero is allowed**, for a free shuttle. Only negative fares are rejected.
- **One fare per operator per effective date.** A second one is rejected, not silently replaced. **Why:** the
  fare in force on a date is never ambiguous, and a mistake can't overwrite a price unnoticed.
- **Before an operator's first fare there is no fare**, and the lookup returns an empty result. **Why:** zero
  would mean a free ride. **Cost:** callers such as PLN-05 must decide what to do without a fare.
- **Past effective dates are allowed.** **Cost:** a backdated fare changes what the lookup says about past dates,
  so a booking must keep its own copy of the fare it was charged (BKG-03).
- **A money column is a `bigint` named `<what>_cents`, in a table with a required `currency` column.** **Why:**
  whole cents are exact, and the name shows the unit. `numeric` is exact too, but allows fractions of a cent.
  **Cost:** dividing by 100 for display, and all amounts in a row share one currency.
- **A test checks the convention on the real schema.** Any floating-point, `numeric` or `money` column must be
  listed in the test as not being money, as the stop coordinates are. **Why:** a name alone can't reveal a money
  column that ignores the convention. **Cost:** an amount hidden in another type, such as `price integer`, text
  or JSON, is left for review to catch.
- **In Java and JSON, money is one type, `Money`: whole cents and a currency.** It can be negative, because
  ledger reversals may need that (SET-05), so the rule against negative fares belongs to fares.
- **A fare has a start date and no end date.** It applies until the operator's next fare. **Why:** two dates could
  leave gaps or overlap, and one can't. **Cost:** a fare can't simply end.

## D16 — Demo town: loaded by the API at startup, only when asked and only into an empty network

*2026-12-23.* **Decided**, for the seeded network (NET-06). The first five points are the owner's rules, the
rest is the design:

- **The demo endpoints are Home and Clinic, and no single operator serves both.** The example from the
  wireframes is kept: a bus from Home to Transfer Stop, 9:05 to 9:20, for $2.00, then a shuttle to Clinic, 9:26 to
  9:39, for $1.50. **Why:** the demo needs a transfer, and the documents and the running app tell the same story.
- **Three operators, one per mode**, with fictional names and `.example` email addresses, which can never
  belong to anyone. Some trips are direct on one operator, because PLN-03 comes before transfers (PLN-04).
- **Home to Clinic works every day, from early morning to late evening**, with a thinner weekend schedule.
  **Cost:** a search at night can find nothing.
- **Loading is a setting: off by default, on in `docker-compose.yml`.** **Why:** a real deployment must never
  gain fictional operators because someone forgot a setting. Tests start empty too.
- **It loads only if there are no operators, stops or routes.** Otherwise it changes nothing and logs that it
  skipped. **Why:** a restart never duplicates data or touches anyone's own. **Cost:** a change to the demo data
  reaches an existing database only after its volume is deleted.
- **The API loads it, through the repositories.** **Why:** some rules exist only in Java (D13, D14), and SQL would
  bypass them. A numbered migration would also run on every database, and could never be edited. **Cost:** about
  a second at the first start, because every trip is checked and saved separately.
- **One transaction, and a failure stops the API from starting.** **Why:** half a town would look like data, so
  the next start would skip it and never repair it. Stopping makes the failure visible. **Cost:** the health check
  can answer a moment before the town is there. Two copies of the API started at the same moment on an
  empty database could also both load it. The local stack runs one.
- **The data is Java code**, with each schedule written as first departure, last departure and interval.
  **Why:** 12 schedule lines describe about 240 trips, and the compiler checks them. **Cost:** changing the data means
  rebuilding the API.
- **The van is a scheduled service here**, on the bus and shuttle model. **Why:** the backlog has no on-demand
  trips. Its $1.25 fare is the example in SET-04 where rounding matters: a 10% fee is 12.5 cents.

## D17 — Before the trip search: no transfer discount, stop descriptions, future dates and one town clock

*2026-12-23.* **Decided**, as a change request (elicitation pass 5) that settles four planning questions before
the trip search is built. The last point, and showing the description, came out of its review on 2026-12-24:

- **An itinerary costs the sum of its operators' flat fares, with no transfer discount.** This closes Q4 and
  confirms A2. PLN-05 already says it, as the sum of the legs' fares, so its text doesn't change.
- **Accessibility information about vehicles is not in the MVP.** This closes Q9. It is recorded as PLN-09
  (Could, unscheduled), so it isn't lost. NFR-07, about accessible screens, is separate and stays in S1.
- **A stop may have a short description**, such as "Main St, northbound side" (NET-02). It is optional, but two
  stops can't have both the same name and the same description, and two with the same name can't both have none.
  **Why:** real towns have same-named stops, and riders must be able to tell them apart. Not every stop has
  something useful to say, so requiring a description everywhere would only produce filler text. **Cost:** the
  first of two same-named stops can stay without a description, so only the other one explains the difference.
- **Riders see the description with the stop's name**, in the search form (PLN-01) and in the suggestions (PLN-02).
  **Why:** stored but not shown, it wouldn't help anyone choose the right stop.
- **A rider can search today or a future date** (PLN-01). The request contains both stop IDs, the date and the
  time, and a past date or time is not submitted. **Why:** schedules differ by day (NET-04) and fares by date
  (NET-05), so a time alone can't say which trips and fares apply. **Cost:** the form has one more field to check.
- **One configured town time zone decides what "now", "today" and "past" mean** (PLN-01). Stored trip times stay
  local, with no time zone (D14). **Why:** a rider's device or a server can be set to another zone, and would then
  accept a departure that has already left or refuse one that hasn't. **Cost:** one more setting, and a second
  town in another zone would need its own.

Only the backlog changes here. The code for NET-02, PLN-01 and PLN-02 follows in later pull requests.

## D18 — Fill gaps in accessibility, sign-in security and long-term care of data

*2026-12-24.* **Decided**, as a change request (elicitation pass 6). The owner asked to fill the gaps; the limits
and the wording are proposals, reviewed in the same pull request:

- **Accessibility is a Must and covers every screen** (NFR-07), not only the rider's. Each screen is also checked
  with a keyboard and with a screen reader. **Why:** an automated scan finds only part of the problems: 57% of
  issues in [Deque's study](https://www.deque.com/automated-accessibility-coverage-report/). Fixing a pattern on
  the first screen is cheaper than on every later one. **Cost:** a person has to do the screen reader check, so
  NFR-08 now allows a criterion that says so to have no automated test.
- **Four sign-in protections join slice S2a**, all Must. **Why:** they protect the accounts that bookings and
  money will depend on, and they shape how sign-in is built, so adding them later would mean redoing it.
  - **Password guesses are limited** (NFR-10): 10 failures in 15 minutes stop attempts for that address for 15
    minutes. **Cost:** someone can block another person's sign-in for a while, so the pause is short and existing
    sessions keep working. Trying one common password on many accounts isn't caught.
  - **Sessions expire** (NFR-11): riders after 7 days unused or 30 days in all, staff and admins after 30 minutes
    or 12 hours. **Why:** a rider needs the ticket at the stop without signing in again, while a staff or admin
    session can change fares and settlements. The limits are within
    [NIST's](https://pages.nist.gov/800-63-4/sp800-63b/aal): 30 days at its basic level, and 24 hours or 1 hour
    unused at the next one.
  - **Requests forged by other websites are refused** (NFR-12). **Why:** a browser can attach a session to a
    request that another site triggered, such as a booking.
  - **HTTPS is required unless a local setting turns it off** (NFR-13). **Why:** over plain HTTP, passwords and
    sessions can be read on the way. Off by default means that a forgotten setting fails safely, as in D16.
    **Cost:** a deployment needs a certificate.
- **Backups (NFR-14) and rider data retention and deletion (NFR-15) are recorded as Could, unscheduled.** **Why:**
  the demo holds no real data, but a real deployment must not start without them. Deleting a rider can't break
  the append-only ledger (NFR-05), so ledger entries must never hold personal data themselves, which S2c has to
  respect. How long trip history is kept, and whether a rider can delete it, are still open (Q7).

This makes the accounts slice larger: S2a goes from 5 to 9 requirements. It doesn't make the project secure by
itself. It covers the gaps found in this review.

## D19 — Trip search API: the request says when, fares follow the boarding date, one shape for itineraries

*2026-12-24.* **Decided**, for stop suggestions (PLN-02), the trip search (PLN-03, PLN-05, PLN-06), stop
descriptions (NET-02) and errors (NFR-09). The first seven points are the owner's rules, the rest is the design:

- **The request carries the date and time, and the API never uses its own clock to decide what "now" is.** **Why:**
  the server runs in UTC, and times are local to the town (D14). **Cost:** the API can't tell that a date is in the
  past, so it answers. Refusing one is up to the search form (PLN-01, D17), and later to checkout.
- **The search covers three hours, both ends included, and can cross midnight.** A search just after midnight also
  finds trips that started the day before.
- **A leg is priced at the fare in force on the date the rider boards it**, also when the trip started the day
  before. This makes "travel date" in PLN-05 precise. **Why:** it is the date the rider sees on the leg. **Cost:** two
  riders on one trip can pay different fares if a new one starts at midnight.
- **A trip whose operator has no fare on that date is not offered**, now also a criterion of PLN-03. **Why:** without
  a price it can't be sold, and it must never look free. **Cost:** nothing tells the operator why its trips are missing.
- **Results are sorted by earliest arrival, then by the later departure**, which means less time on the way.
- **An itinerary is a list of legs with a fare each and a total**, although there is only one leg for now. **Why:**
  PLN-04 can add legs without changing the format. The total is calculated from the legs, never kept beside them, so the
  two can't disagree.
- **No matching trips is an empty list, not an error.**
- **On a loop, each trip is listed once**, with the earliest arrival within the window and the latest departure that
  makes it. **Why:** it follows the sorting rule. **Cost:** another way to ride the same trip isn't shown.
- **The search works back from the boarding date to the day the trip started**, by dividing the stop's minutes by
  1440. **Why:** yesterday's trips, tomorrow's and trips of more than a day need no special case.
- **PostgreSQL decides whether two stops are too alike.** A unique constraint covers name and description, and treats
  two missing descriptions as equal. A description never has spaces at its ends. **Why:** two saves at the same moment
  can't both pass. **Cost:** capitals count as a difference, so "Main St" and "main st" can both exist. Names and
  descriptions are limited to 200 characters, because the index can't hold very long text. The migration stops if an
  existing database already has two stops with one name; the demo town has none.
- **An error is a `code` and a `message`.** Bad input is status 400, also for an unknown stop, so 404 always means that
  the address itself is wrong. **Cost:** Tomcat itself refuses some addresses before our code sees them, such as one
  with a raw `|`, an encoded slash (`%2F`) or thousands of characters. It answers with a plain HTML page, without details.

## D20 — Trip search screen: one page, town time from the API, checks in a real browser

*2026-12-24.* **Decided**, for the first rider screen (PLN-01, NFR-07, and the screen side of PLN-02, PLN-03, PLN-05,
PLN-06 and NFR-09). The first five points are the owner's rules, the rest is the design:

- **The search form is the home page**, with a small API status. "Leave now" is the default, and "Leave at" takes today
  or a future date, and a time.
- **The town's time zone decides "now", "today" and "past"**, as in D17, not the zone of the rider's device.
- **A stop must be picked from the suggestions.** Typed text alone is not a stop. **Why:** two stops can share a name,
  and the search needs an ID.
- **An empty result offers a search three hours later**, without promising that it helps. **Why:** if no operator runs
  the whole way, no direct trip will ever be found, and transfers come with PLN-04.
- **A failed search keeps what the rider typed.** The API's own message is shown if the reply is in its error format,
  and a general one otherwise, such as for a proxy's error page.
- **The time zone is a setting of the API, `TOWN_TIME_ZONE`, and the client asks for it** (`GET /api/town`). **Why:** the
  client is static files, so its own setting would be fixed when the image is built, and checkout will need the same
  zone in the API to refuse past departures. **Cost:** one more request, and no search without its answer, because
  guessing the zone could search the wrong day.
- **The demo town is in `America/New_York`**, which matches its coordinates. This is also the default. An unknown zone
  stops the API from starting.
- **"Now" is the clock of the rider's device, converted to the town's zone.** **Cost:** a device whose clock is wrong,
  not only in another zone, searches the wrong time.
- **Results appear on the same page**, below the form on a phone and beside it on a wide screen, and take the focus.
  **Why:** the rider can change the search without going back, and the focus brings a screen reader and a small screen
  to the answer. **Cost:** a search has no address of its own to share or bookmark.
- **Times are shown as 9:05 AM.** A time that isn't on the date searched says "next day", also a departure, because the
  three-hour window can cross midnight.
- **Browser checks use Playwright and axe in the `client` job**, with stand-in replies instead of the API. **Why:** jsdom
  can't measure contrast or layout, and fixed replies make every state repeatable. **Cost:** the replies could drift
  from the real API, so the smoke test makes the same requests to the real stack, and the client checks every reply.
- **What a screen reader says was checked by ear, because the scan can't judge it.** The owner's checks with Orca failed
  on a page without axe violations. So required fields say "(required)" in their label, the hint inside an empty stop
  field is also its description, and each suggestion, the search and each trip are read as sentences instead of the
  pieces of their drawing. "Leave now" and "Leave at" are below each other, because Orca's Down key moves by line.
  **Cost:** these texts are twice in the page, from the same data.
- **Known limit:** when Orca reads a whole page aloud, as it does after loading it, it skips every empty text field, also
  on a page with nothing but plain fields. They are read when the rider moves to them.
- **Overpass, an open font based on American road signs, is served with the client.** **Why:** loading it from another
  company's server would tell them about every visitor.

## D21 — A time zone per stop, a travel date per booking, and a web address per search

*2026-12-24.* **Decided**, as a change request (elicitation pass 8) to settle before slice S2b. The first three points
are the owner's decisions, the rest are proposals that the owner accepted in review:

- **Each stop has its own time zone** (NET-02). A departure is shown in the origin's local time and an arrival in the
  destination's, as on a flight booking (PLN-03, PLN-04, BKG-05). This replaces the single town time zone of D14, D17
  and D20. **Why:** a longer trip can cross a time zone, such as Tallahassee to Pensacola, and riders go by the clock
  where they are. **Cost:** every stop needs one more fact, and every time shown needs its stop.
- **A booking records the travel date of each leg, and the ticket shows it** (BKG-03, BKG-05). **Why:** scheduled trips
  repeat every week, so "the 9:05 bus" doesn't say which run was bought.
- **A trip search gets its own web address**, to share, bookmark and use with Back. It is recorded as PLN-10 and not built
  now. This removes a cost that D20 accepted.
- **All times of a trip are stored in the time zone of its route's first stop**, and converted for display (NET-04).
  **Why:** local times can go backwards, because a bus that leaves at 9:00 Eastern can arrive at 8:30 Central. In one
  zone they always increase, so the rule that PostgreSQL enforces (D14) stays as it is. GTFS, the common format for
  transit schedules, stores a trip's times in one zone
  [for the same reason](https://gtfs.org/documentation/schedule/reference/#stopstxt). **Cost:** what is stored isn't what
  the rider sees, so the schedule screen (OPS-04) will have to say which zone a time is in. Changing
  a route's first stop, or that stop's zone, would move every stored trip on it, so OPS-03 will need a rule for that.
- **A trip starts at its clock time, and the rest of its times count real minutes from there.** This removes a cost that
  D14 accepted, times an hour off on the nights when clocks change. **Why:** travel time and "has it left yet?" need the
  real moment. **Cost:** a trip that starts in the hour the clocks skip or repeat needs a rule of its own when this is built.
- **A time zone is a place-based name, such as `America/New_York`**, not an offset such as UTC-5. **Why:** an offset
  ignores daylight saving time. It is stored with the stop, not worked out from the coordinates, which would need a map
  of all zone borders. **Cost:** nothing notices a wrong zone on a stop.
- **The origin decides "now", "today" and "past"** (PLN-01), and the date at the boarding stop decides the fare (PLN-05).
  **Why:** that is where the rider boards. The rule of D19 is the same, but its way of finding the day a trip
  started, dividing minutes by 1440, isn't enough across zones: a trip that starts at 00:10 on Saturday can leave a stop
  further west at 23:40 on Friday.
- **A booking leg also records the date on which its trip starts.** **Why:** a rider who boards at 00:10 on Saturday can be
  on Friday's run. Both dates are needed to find everyone booked on one run (OPS-04). The times are stored with their
  zones and the exact moment, because 1:30 AM happens twice on the night when clocks go back. A later change to a stop
  or schedule doesn't change what was sold.
- **PLN-10 is a Should in slice S3.** **Why:** PLN-04 changes the results screen in that slice anyway, and nothing depends
  on it. A search for a chosen time keeps that time in its address. One for "leave now" stays "now", because its time
  would already have passed a minute later. **Cost:** a "leave now" link can show other trips than the sender saw.
- **Checkout shows each leg's travel date and times** (BKG-01), **and a trip that has left can't be bought.** It is refused
  when checkout opens and again on payment (BKG-02). **Why:** a rider must see which day they pay for, and a trip can leave
  while checkout is open. The API checks, because it takes the money and a device's clock can be wrong. **Cost:** the API
  needs its own clock there, unlike in the search (D19). It compares exact moments, so its own time zone doesn't matter. A repeat of
  a payment that already went through still returns its booking, also after departure (BKG-04).
- **One time zone setting for the whole platform decides dates that belong to no stop** (SET-01, ADM-03, SET-06, OPS-01,
  OPS-02). This closes Q10. **Why:** a new commission rate then starts at the same moment everywhere, and every booking
  falls in exactly one settlement period. Fares are different: their date is the one at the boarding stop. **Cost:** for an
  operator in another zone, a period doesn't start at its own midnight. The setting must not change once there are
  settlements, or entries near midnight would move to another period.

The demo stays one town in one time zone (A1), so tests, not the demo, cover a trip across zones.

Only the backlog changes here. NET-02, NET-04, PLN-01 and PLN-03 are open again until the code follows. It has to come
before S2b, because bookings store these times. Until then the app uses the town's time zone, as in D20.

## D22 — How time zones per stop are built

*2026-12-25.* **Proposed**, for NET-02, NET-04, PLN-01 and PLN-03, and reviewed in the same pull request. D21 decided what
the app does. This is how, and the rule for clock changes that D21 left open:

- **A trip that starts in the hour that the clocks skip leaves an hour later, and one in the hour that they repeat leaves
  the first time.** A 2:30 bus leaves at 3:30 on the night in March, and a 1:30 bus at the first 1:30 in November.
  **Why:** the trip still runs, exactly once, and a rider who mixes up the two 1:30s is early and not late. Calendars
  follow [the same rule](https://www.rfc-editor.org/rfc/rfc5545#section-3.3.5), and so does Java. A search for such a time
  is read in the same way.
- **One Java class, `TripStart`, turns stored minutes into real times. SQL only narrows down the trips.** **Why:**
  PostgreSQL chooses the second 1:30 and has its own copy of the time zone data, so two calculations could disagree.
  **Cost:** the database returns some trips that Java then discards.
- **PostgreSQL and Java both check a stop's time zone.** The database accepts only names in the regions that are places,
  such as `America/` and `Europe/`, which excludes `EST` and `Etc/GMT+5`, and only zones that it knows. **Cost:** older
  names such as `US/Eastern` are refused too, and only Java checks capitals.
- **Existing stops get `America/New_York`, and new ones have to say theirs.** **Why:** that was the default of
  `TOWN_TIME_ZONE`, and the demo town is there, so nobody has to delete their local database. **Cost:** a database that used
  another `TOWN_TIME_ZONE` has to be corrected by hand.
- **The setting `TOWN_TIME_ZONE` and `GET /api/town` are gone.** Each stop comes with its time zone, so the client knows what
  time it is there as soon as the rider picks it. **Cost:** without an origin there is no "today", so the date of "Leave at"
  stays empty until there is one.
- **Times in the API have their offset from UTC**, such as `2027-01-04T09:05:00-05:00`. **Why:** the first part is what the
  rider sees, and the whole is an exact moment, so travel time can be calculated and the two 1:30s differ.
- **The answer to a search says which three hours it covered.** **Why:** on a night when the clocks change, 11:30 PM plus
  three hours isn't 2:30 AM. This way only the API has to know.
- **Times name their zone only if two times in the results differ in it**, as "EST" on the screen and "Eastern Standard
  Time" for screen readers. Then all of them do. **Why:** in a town with one zone it would only be noise.
- **An error about the past says what time it is at the origin.** **Why:** a rider in another time zone would otherwise be told
  that a time has passed that hasn't on their own clock.
- **A search can also send the offset**, which says which 1:30 is meant on the night when the clocks go back. The client
  sends it for "leave now" and "Search three hours later", where it knows it. **Why:** otherwise "leave now" in the second
  1:50 would list buses that have left, and miss those of the last hour. **Known limit:** a rider who types 1:30 with
  "Leave at" gets the first one.
- **The date that "Leave at" fills in follows the origin**, until the rider enters one. **Why:** it means "today", and that
  can be another day at another stop.
- **A stop's error is part of its field's label. The errors of the date and time are in live regions above them.** **Why:**
  the owner's check with Orca heard an error twice. Orca reads a field's description with the field, and again because it has
  just changed. A label is read once, except on a date or time, where the browser puts another field inside, for the month
  or hour, with the same label. A live region is read once, right after the field. It is announced again after each
  attempt and each time the rider comes back to the field. Orca ignores a text equal to the last one it announced, so
  every second one ends in a space that isn't read. As a description added after the rider leaves, the error was read on
  each part of the date: month, day, year and picker. **Cost:** two patterns, and code that
  counts announcements. Only Orca was tested.

## D23 — Accounts: server sessions, Argon2id, closed by default

*2026-12-25.* **Decided** by the owner from a plan for slice S2a, for NFR-01, ACC-01 to ACC-03, NFR-02 and NFR-12. Later parts
of the slice add the guess limit, the session limits, the screens and HTTPS:

- **Sessions live on the server, in PostgreSQL, through Spring Session.** The browser only holds a random ID, in a cookie that
  scripts can't read. **Why:** signing out has to end a session at once (ACC-02), and staff sessions have to end after 30
  unused minutes (NFR-11). A self-contained token stays valid until it expires, unless the server keeps a list of cancelled
  ones, which is a session table again. **Cost:** a few small queries per request with a session, and session IDs are stored as they
  are, so a leaked database would expose live sessions. A session table of our own could hash them, but it would be security
  code of our own to maintain.
- **A session holds only the ID of the account.** The account and its role are read for each request. **Why:** a changed role
  or a deleted account counts at once, and no copy can be out of date.
- **Signing in always starts a new session.** **Why:** otherwise someone could plant a session ID in a browser beforehand and
  share the session afterwards.
- **Passwords are hashed with Argon2id**, with the minimum settings that
  [OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html) recommends: 19 MiB of memory, 2
  passes and 1 thread. **Why:** the memory makes guessing on graphics cards expensive, and bcrypt, the alternative, usually
  reads only 72 bytes. A `CHECK` on the table refuses anything that isn't such a hash. **Cost:** another library, Bouncy
  Castle, and 19 MiB for each sign-in in progress.
- **Passwords have 12 to 128 characters, and no other rule.** The backlog sets the 12.
- **An account has one role, in a column.** **Why:** nothing in the backlog needs two. Registering only creates riders.
- **Everything is closed unless it is on a short public list** (NFR-02). `/api/operator/**` and `/api/admin/**` are reserved
  for their roles, before S4 fills them. **Why:** a forgotten endpoint fails safely. **Cost:** a guest now gets a 401 for an
  address that doesn't exist, where it was a 404. That also hides which addresses exist.
- **Forged requests are refused with Spring Security's protection for single-page apps** (NFR-12): a request that changes data
  must repeat the value of a cookie in a header, which another website can't read. It covers signing in and registering too.
  The session cookie is also `SameSite=Lax`. **Why:** OWASP recommends
  [the framework's own protection](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html),
  with `SameSite` only as a second layer. **Cost:** it depends on no `GET` endpoint ever changing data, which no test can check.

**Known limit:** registering with a taken address is refused, so anyone can find out whether an address has an account. The
message says nothing else. Hiding it needs a confirmation by email, and then a rider couldn't be signed in right after
registering, as ACC-01 asks. The owner accepted this for now, to look at again with password reset (ACC-05), which needs email too.

**Open for S4:** nothing creates the first platform admin yet. ADM-01 needs one.

## D24 — How the limits on password guesses and sessions are built

*2026-12-26.* **Decided**, for NFR-10 and NFR-11, and reviewed in the same pull request. The limits themselves are in the
backlog (D18). This is how:

- **An attempt to sign in counts as failed before the password is checked**, and is deleted if the password was right.
  **Why:** otherwise many guesses sent at once would all be checked before the first one counted. **Cost:** a write for each
  attempt, and two for a successful one.
- **Signing in erases earlier failures.** The owner decided this, as a change to NFR-10 (elicitation pass 9). **Why:** it is
  what [NIST](https://pages.nist.gov/800-63-4/sp800-63b.html) recommends and what
  [ASP.NET Core Identity](https://learn.microsoft.com/en-us/aspnet/core/security/authentication/identity-configuration)
  does, and someone who mistypes now and then isn't refused. **Cost:** each time the user signs in, an attacker gets another 10
  guesses, which is still very few.
- **The attempts are in PostgreSQL**, not in the API's memory. **Why:** a restart doesn't forget them, and they still work if
  the API ever runs more than once.
- **An attempt stores a hash of the address, for about half an hour.** **Why:** people sometimes type a password into that
  field. **Cost:** a hash hides only what is hard to guess. Someone with the database could still test whether a known address
  was used. Old rows are deleted at the next attempt that isn't refused, by anyone.
- **The limits of a session are in `Role.java`.** Spring Session ends an unused one. Our own check ends one that is too old,
  because Spring Session has no limit for that. **Cost:** any request with the cookie counts as use, also to a public endpoint. That is how
  [OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html) describes it too.
- **A changed role ends the session.** Beside the ID of the account (D23), the session holds the role that it began with.
  **Why:** the limits belong to a role, and a rider's session, unused for days, must not become an admin's. **Cost:** the
  user has to sign in again.
- **An old session ID gets `SESSION_EXPIRED`, and no ID gets `NOT_SIGNED_IN`.** **Why:** the web client has to tell a user that
  their session expired. **Cost:** a session that ended in another way, such as with a deleted account, says "expired" too.
- **The browser keeps the cookie for 60 days**, longer than any session. **Why:** a rider stays signed in after closing the
  browser, and the API can still see that there was a session. The server alone decides when a session ends.

## D25 — Account screens: three pages, one password field, and the focus on what changed

*2026-12-27.* **Decided**, for the screens of ACC-01 and ACC-02, and the screen side of NFR-11 and NFR-12. The owner chose React
Router, the small account page and showing both password limits beforehand. The rest is the design:

- **The web client has pages with their own address**: the trip search, `/register`, `/sign-in` and `/account`. **Cost:** going
  to another page forgets the trip search. PLN-10 (S3) fixes that, with an address for each search.
- **One password field, with "Show password"**, instead of typing it twice. **Why:** it is what
  [web.dev](https://web.dev/articles/sign-up-form-best-practices) recommends, and
  [NIST](https://pages.nist.gov/800-63-4/sp800-63b.html) recommends a way to see the password. The fields also tell password
  managers what they are for. The password is hidden again before it is sent, so that the browser doesn't remember it as
  ordinary text. **Cost:** a mistyped password that nobody looked at locks the rider out, until ACC-05 adds a reset.
- **The client checks what a rider can fix before sending: what is missing, the shape of the address, and the length of a new
  password.** The API checks everything again. Signing in only checks what is missing, so that every other mistake gets the
  same answer (ACC-02).
- **The client never stores who is signed in.** It asks the API when it loads, and again on every page that needs an account.
  **Why:** the session cookie can't be read by scripts, on purpose, and a session can end at any time. **Cost:** one more
  request, and the header can be out of date until the next one.
- **An expired session is only mentioned when the user opens something that needs an account** (NFR-11). They sign in, and are
  then back at that page. Its address is kept in the browser's history and not in a link, so another website can't choose
  where someone lands after signing in.
- **If the API doesn't answer, nobody is called signed out.** The account page says what happened and offers to try again.
  **Cost:** if it already fails while the client loads, the header offers to sign in, also to someone who is signed in.
- **After a change of page, the heading gets the focus, and after a failed request, the message does.** **Why:** the button
  that had it is often gone.
- **Three details are only there for Orca**, found by ear by the owner and with Orca 46 and 48.1, because the scan passes
  without them. A page lets go of the old focus and text cursor first, and its heading gets the focus 150 ms later.
  Otherwise the new page is often silent. An error in the field that already has the focus is also announced, because Orca
  reads a label only when its field gets the focus. And a failure is a paragraph inside the element with the focus, or it is
  read twice. **Cost:** another version may read such an error twice, as Orca 46 does. Orca 46 also still misses a heading
  now and then, but always says that the user signed in or out.

## D26 — HTTPS: who checks it, and what happens to plain HTTP

*2026-12-27.* **Decided**, for NFR-13. The setting, off by default and on in the local stack, is from the backlog (D18). This is
how it is built:

- **The proxy of the host handles HTTPS and says so in `X-Forwarded-Proto`.** Our web server and API have no certificate.
  **Why:** hosting platforms do this for you and renew the certificate. **Cost:** a host whose proxy doesn't send that header
  redirects forever, and the API refuses everything. That fails safely, and is easy to notice.
- **The setting is `ALLOW_HTTP`**, for the web server and the API. **Why:** a deployment that forgets it is protected.
  **Cost:** running the API without Docker needs `ALLOW_HTTP=true`.
- **Pages are redirected to HTTPS, but the API refuses plain HTTP** with a 403, `HTTPS_REQUIRED`. **Why:** people type
  addresses without `https://`. A program that sends a password over plain HTTP has already exposed it, and a redirect would
  hide that mistake. The API checks it itself, before anything else, so it is also protected without the web server.
  **Cost:** a host's health check has to send `X-Forwarded-Proto: https` too.
- **Cookies are `Secure` whenever the request came over HTTPS**, so the browser never sends them over plain HTTP. With the
  setting off, that is always.
- **Browsers are told to use only HTTPS for this host for a year** (`Strict-Transport-Security`), as
  [OWASP](https://cheatsheetseries.owasp.org/cheatsheets/HTTP_Strict_Transport_Security_Cheat_Sheet.html) recommends.
  **Why:** the redirect itself is sent over plain HTTP, where someone in the network could change it. It leaves out other hosts under the
  same domain, which may not be ours. **Cost:** once a browser has seen it, the host can't go back to plain HTTP for a year.
- **`X-Forwarded-Proto` can be faked by whoever reaches the containers directly.** The API only believes it from a private
  network, and the web server always does. Someone who fakes it only gives up their own protection.

## D27 — Riders need an account to book

*2026-12-28.* **Decided** by the owner, which closes Q6 and confirms A7: anyone can search, but booking needs an account. A
guest who chooses a trip is asked to sign in, and is then back at that trip (BKG-01). **Why:** My trips (BKG-06) and a refund (BKG-08)
need to know whose booking it is, and the app can't send email, so a guest would have no way to get a lost ticket back.
**Cost:** one more step before the first booking. Guest booking can still be added later, as a change request. No
requirement changes.

## D28 — What a booking keeps, and the commission rate

*2026-12-28.* **Proposed**, for BKG-03 and SET-01, and reviewed in the same pull request. D15 and D21 decided what a booking
has to record. This is how:

- **A booking copies what can change later**: fares, times, time zones and the commission rate. Operators, trips and stops
  are references. **Why:** a new fare or timetable must not change what was sold, while a renamed stop should show the name that
  is on its sign today. **Cost:** an operator, trip or stop that was ever booked can't be deleted, which OPS-03 and OPS-04
  will have to handle.
- **Each time is stored as the exact moment, the clock at the stop and its time zone.** **Why:** the clock alone is ambiguous
  when clocks go back, and the other two alone would show another time than the ticket if a country changed its time zone
  rules. **Cost:** the clock could disagree with the moment. A `CHECK` only refuses a difference that no time zone has. A
  stricter one would use PostgreSQL's time zone data, and a backup might then not load after an update of that data.
- **The total isn't stored.** It is the sum of the legs' fares, as in the search (D19). The payment will record what was
  charged (BKG-02).
- **The commission rate is a whole number of hundredths of a percent**: 10% is 1000. **Why:** it is exact, and the fee can be
  calculated in whole cents without any fraction. It also allows a rate such as 7.25%.
- **The initial rate of 10% comes with the database, from 2026-01-01.** **Why:** it isn't demo data: no booking can be made
  without a rate, and a missing one is an error, never 0%.
- **The booking keeps its rate, although the date would find it again.** **Why:** the same reason as for the fare: a rate added
  later with a past date must not change what operators are owed.
- **The platform's time zone is the setting `PLATFORM_TIME_ZONE`**, with `America/New_York` as the default, which the owner
  chose. An unknown zone stops the API from starting.
- **The search names each ride**: the trip, the day it starts, and the positions on the route where the rider gets on and off.
  Checkout will send this back, and the API looks up the times and fares again. **Why:** a price from the browser can't
  be trusted. Positions and not stops, because a loop can pass a stop twice (D13). **Cost:** if a route changes between search and
  checkout, the same positions can mean other stops, so checkout has to show the rider what it found (BKG-01).

## D29 — The platform's fee is rounded half up on each leg

*2026-12-28.* **Decided** by the owner, which closes Q1: the fee of each leg is rounded to a whole cent, with half a cent up,
and the platform keeps the sum. SET-04 stays as it is. **Why:** a rider or an operator can check it by hand, and it moves at
most half a cent per leg. **Cost:** a fee that ends in exactly half a cent always goes the platform's way: of a $1.25 leg it gets
$0.13 and the operator $1.12. Checkout already shows this split (BKG-01), before the ledger stores it (S2c).

## D30 — Checkout and payment: agree to what was shown, charge once, never lose a charge

*2026-12-28.* **Proposed**, for BKG-01, BKG-02 and BKG-04, and reviewed in the same pull request:

- **The payment says what the rider agreed to.** Checkout comes with a fingerprint, a hash of all that it shows, and the client sends it
  back. If anything has changed, such as a fare or a time, nothing is charged and the rider has to look again. **Why:** the price always
  comes from the API, so without this a rider could pay another one than they saw. **Cost:** a new version of the API can change
  the fingerprint too, and then a rider who had checkout open has to look again.
- **The client makes a random ID when checkout opens, and sends it with each attempt to pay.** The API books each ID once
  for each rider, and a repeat gets the same booking, also after the trip has left. The same ID for another trip is refused. **Why:** only
  the client knows whether a second request is a repeat or a second ticket. Payment providers work the same way, such as
  [Stripe](https://docs.stripe.com/api/idempotent_requests). Two requests at once share one booking, because of a unique constraint
  in PostgreSQL, and one key at the provider, which charges a key once.
- **Paying has three steps: save the booking as pending, charge, then confirm it together with its payment in one transaction.**
  **Why:** the provider can't take part in our transaction, so a crash between the charge and the commit is always possible. The
  pending booking has the key of the charge, so the charge can always be found again
  ([how others do it](https://brandur.org/idempotency-keys)). A pending booking isn't sold, so everything else must skip it.
- **An interrupted payment is finished by the rider's next attempt, or by a job that runs each minute** and takes what is more than two
  minutes old. It first closes the key at the provider. If the rider was charged, the booking is confirmed, even if the trip has left or
  its fare has changed, because they paid in time for what they saw. If not, the booking is deleted, and a closed key can't
  be charged later by a request that was still on its way. Until then the rider reads that the payment isn't confirmed yet, never that
  nothing was charged. **Alternative:** authorize first and capture later. It has the same gap, between the capture and our commit.
  **Known limit:** if a request hangs before it saves the booking, and the rider tries again and is refused, the first one can still
  go through. The rider then has a booking for what they paid, but was told that they didn't. My trips (BKG-06) will show it.
- **The mock provider keeps its charges in a table of its own**, as a real one would in its own system, and refuses to run inside a
  transaction. **Why:** otherwise a rollback or a restart would make the mock forget a charge, and the tests would pass for the wrong
  reason. **Before a real provider:** check how it can cancel a charge that is still on its way, because `close` relies on it.
- **A decline leaves nothing behind**, and the rider can try again with the same checkout.
- **The mock provider has two test cards, one approved and one declined. The app never asks for a card number.** **Why:** nobody
  should type a real card into a demo, and with a real provider its own form asks for it, so that card numbers never reach our server.
- **A free trip is booked without a payment**, because there is nothing to charge, and providers refuse an amount of zero.
- **A trip can be bought until the moment it leaves the rider's first stop**, by the API's clock (D21).
- **Only riders can book.** An account has one role (D23), so staff and admins need a second account for their own trips.
  Decided by the owner. **Why:** it keeps work access apart from personal trips, and opening it later is easier than closing it.
- **A booking reference has 8 random characters, without those that look alike**, such as 0 and O. **Why:** it can be read aloud, and
  doesn't tell how many bookings there are.

## D31 — Checkout and ticket screens: the address names the trip, and the tab remembers the purchase

*2026-12-28.* **Proposed**, for BKG-01, BKG-02 and BKG-05, and reviewed in the same pull request:

- **The address of checkout names the rides**, such as `/checkout?ride=12_2027-01-04_1_3`. **Why:** signing in, reloading and going back
  then keep the trip without anything stored. Prices and times aren't in it: the API looks them up each time (D28).
- **The checkout ID stays in this browser tab until the trip is booked.** **Why:** if the answer to a payment gets lost, a rider may
  reload the page or have to sign in again. With a new ID, that would be a second purchase. After the booking it is forgotten,
  so that the same trip can be bought again for somebody else.
- **After such a payment, checkout first asks the API what became of it** (`GET /api/checkout/<checkout ID>`). If it worked, the rider
  gets the ticket, even if the trip has left or changed since. If that isn't known yet, the page says so. A rider who went to another
  page while paying is told too. **Why:** otherwise "this trip has already left" would hide a trip that the rider paid for. **Known limit:** a rider who opens a new tab instead starts a
  new purchase. The first one is still finished (D30), and My trips (BKG-06) will show it.
- **Without a clear answer to a payment, the page says that it isn't confirmed and that trying again is safe**, never that nothing was
  charged.
- **If the trip changed before the payment, checkout shows the new version** below the message, and the rider pays for that or leaves.
- **A ticket has its own address, `/tickets/<reference>`, and only the rider who booked it can open it.** For anyone else the answer is
  the same as for a reference that doesn't exist. **Why:** a reference is short and shown to drivers, so it must not be enough to
  see where somebody travels.
- **The ticket shows times and fares as sold, but the names of today** (D28), because the rider looks for the name on the sign.
- **After paying, the ticket's heading is "Your trip is booked".** **Why:** Orca reads the heading of a new page, but not always
  a notice below it.
- **The two test cards are choices on the page**, and it says that no real money moves.
