# Requirements elicitation — passes 1 to 9

This document records the context behind the backlog: the problem, who the stakeholders are, how
things work today versus with the platform, what is in and out of scope, the assumptions made,
and the questions still open. The requirements themselves are in [backlog.md](backlog.md).

## 1. Problem statement

People in a city or town often depend on several independent transit providers — a city bus, a
private shuttle, a demand-response van. Each one has its own schedule, its own app or ticket and its
own payment. A trip that needs two providers means planning the transfer by hand and paying twice,
which makes getting to a job, a doctor, family or school harder than it should be.

The platform is a **mobility-as-a-service (MaaS) integration platform**: one app that plans trips
across independent operators, sells a single ticket for the whole trip, and splits the revenue
among the operators whose services the rider used.

## 2. Method

Elicitation followed the course's three steps, iterated: understand the **application domain**,
understand the **business processes**, then derive the **initial requirements**.

- **Client proxy.** There is no external client, so the product owner (Agustin Camus) acts as the
  customer proxy, speaking for riders, operators and the platform business.
- **LLM-assisted.** A large language model (Claude, by Anthropic) drafted the stakeholder analysis,
  UI sketches and requirements from the product owner's Assignment 1 answer and follow-up
  conversation. The product owner reviewed and directed every step. The prompts are recorded in
  [`prompts/`](../prompts/).
- **Sketches as an elicitation aid.** Four rough screens were drawn to make the flow concrete (§8).
- **Validation.** The backlog is stored as data (`backlog/requirements.yaml`). A script checks that
  every dependency exists, that there are no cycles, that no requirement depends on one scheduled in
  a later slice, and that no *Must* depends on a lower priority.

## 3. Application domain

| Concept | What it means here |
|---|---|
| Mobility as a service | Combining several transport services into one service that riders plan and pay for in one place. |
| Operator | An independent company or agency that runs vehicles on routes to a schedule and sets its own fares. |
| Fare collection | Today each operator collects its own fares. On the platform, the rider pays once and the platform collects on the operators' behalf. |
| Revenue allocation (clearing) | Deciding how much of one payment each operator is owed. Here: each operator gets the fare for its own legs, minus the platform's commission. |
| Settlement | Periodically totalling what each operator is owed and issuing a statement and payout. |

## 4. Stakeholders

| Stakeholder | Interest | Represented in the backlog by |
|---|---|---|
| **Rider** | Find a trip across providers, pay once, trust the price | PLN, BKG, ACC epics |
| **Operator** (owner and staff) | More riders; be paid correctly and on time; control their own routes and fares | OPS, SET, NET epics |
| **Platform admin** | Onboard operators, keep the money correct, handle exceptions | ADM, SET epics |
| **Product owner** | A viable, demoable product, built on the chosen stack | FND epic, constraints, portfolio goal G1 |
| **Payment provider** (external system) | Receives charge and refund requests | Mocked this term (BKG-02, BKG-08) |
| **Transit agency or city** (future) | Better access to services; possible licensing customer | Out of scope this term |

## 5. Business processes

**Today (as-is).** A rider checks each provider's app or timetable separately, works out a
transfer, buys a ticket from each provider and hopes the connection works. Each operator sells only
its own tickets and has no way to share revenue on a combined trip.

**With the platform (to-be).**

1. An operator is onboarded and loads its routes, schedules and fares.
2. A rider searches from A to B; the planner returns itineraries, including ones that transfer
   between operators at shared stops.
3. The rider checks out once for the whole itinerary and receives one ticket.
4. On payment, the platform writes ledger entries: each operator's share for its legs, and the
   platform's commission.
5. Each operator sees its earnings; periodically the platform settles and issues statements.

## 6. Scope

**In scope this term:** web client for riders, operators and admins; one small fictional town with
three operators; trip planning with up to two transfers at shared stops; one checkout and one
payment per itinerary (mock payment provider); ledger, revenue split, settlement and refunds.

**Out of scope this term** (recorded so it doesn't creep in):

- Real payment processing and real money movement to operators
- Live integration with real operators' systems or published timetable feeds
- Real-time vehicle tracking and delay prediction
- Walking legs between stops that are not shared (recorded as PLN-08, *Won't*)
- Native mobile apps (the web client is responsive instead)
- Multiple cities (routes may cross time zones since D21, but the demo stays one town), zone or distance-based fares, passes and subscriptions
- Advertising

## 7. Assumptions, constraints and open questions

### Assumptions

| # | Assumption | Affects |
|---|---|---|
| A1 | One small town, three operators, a fictional demo network. The town is in one time zone, but each stop has its own, so routes may cross zones (changed in pass 8, D21) | NET-02, NET-06, PLN-03, PLN-04 |
| A2 | Each operator charges a flat fare per leg; no transfer discounts (confirmed in pass 5, Q4) | NET-05, PLN-05 |
| A3 | One currency (USD) | NFR-03 |
| A4 | Revenue comes from a commission on each booking, initially 10% (Assignment 1 also listed ads, licensing and subscriptions; those are deferred) | SET-01 |
| A5 | Riders pay in full at booking; full refund only before the first leg departs | BKG-02, BKG-08 |
| A6 | Vehicles do not sell out (no seat capacity is modelled) | BKG-02 |
| A7 | Riders must have an account to book; anyone can search (confirmed in D27, Q6) | BKG-01, NFR-02 |

### Constraints

| # | Constraint |
|---|---|
| C1 | Stack: React with TypeScript, Java with Spring Boot, PostgreSQL (FND-01) |
| C2 | Built by one developer supervising AI-generated code; every change is reviewed by a person (FND-04) |
| C3 | *Retired in pass 2 (D9), replaced by goal G1.* Was: the MVP (slices S0–S3) has to be demoable within the Fall 2026 term |
| C4 | Runs locally with Docker on Windows, macOS or Linux (FND-01) |

### Portfolio goal

| # | Goal |
|---|---|
| G1 | Deliver the MVP (slices S0–S3) as a public portfolio project that anyone can run locally and demo end to end, built through a visible AI-assisted, human-reviewed workflow. It has no fixed deadline. |

### Open questions

| # | Question | Related requirements |
|---|---|---|
| Q1 | *Answered on 2026-12-28 (D29): yes.* Was: is "round each leg's commission half up, platform keeps the sum" acceptable to operators? | SET-04 |
| Q2 | Who bears payment-processing fees: the platform, the operators, or the rider? | SET-02 |
| Q3 | Should a rider get a partial refund for unused legs after the first leg departs? | BKG-08, SET-05 |
| Q4 | *Answered in pass 5 (D17): no. An itinerary costs the sum of its operators' flat fares, one per leg, with no transfer discount.* Was: will operators want combined or transfer fares instead of a sum of flat fares? | PLN-05, NET-05 |
| Q5 | How often should settlements run: weekly, or monthly? | SET-06 |
| Q6 | *Answered on 2026-12-28 (D27): no. Anyone can search, but booking needs an account.* Was: should guests be able to book without an account? | BKG-01 |
| Q7 | How long is a rider's trip history kept, and can a rider delete it? | BKG-06, NFR-15 |
| Q8 | What should happen to booked riders when an operator cancels a scheduled trip? | OPS-04, BKG-08 |
| Q9 | *Answered in pass 5 (D17): not in the MVP. Recorded as PLN-09 (Could, unscheduled).* Was: do riders need vehicle accessibility information (e.g. wheelchair access) when choosing a trip? | PLN-03, PLN-09 |
| Q10 | *Answered in pass 8 (D21): one time zone setting for the whole platform.* Was: which time zone decides dates that belong to no stop: when a commission rate takes effect, and where a settlement or earnings period starts and ends? | SET-01, ADM-03, OPS-01, OPS-02, SET-06 |

## 8. UI sketches

Four rough screens were sketched during elicitation to check the flow end to end. All names,
times and prices are placeholders.

| Screen | What it shows | Requirements |
|---|---|---|
| Rider: search | From, to, and when; recent trips | PLN-01, PLN-02 |
| Rider: itineraries | Map placeholder; options with duration, price, operators and transfers | PLN-03, PLN-04, PLN-05 |
| Rider: checkout | Each leg and its fare, one total, "where your fare goes" (Operator A $1.80, Operator B $1.35, platform fee $0.35), pay once | BKG-01, BKG-02, SET-03 |
| Operator: payouts | Legs carried, gross fares, platform fee, net payout; ledger entries with status | OPS-01, OPS-02 |

## 9. Glossary

| Term | Meaning |
|---|---|
| **Itinerary** | One way to get from origin to destination: one or more legs in order. |
| **Leg** | Part of an itinerary ridden on one operator's scheduled trip, from boarding stop to alighting stop. |
| **Transfer** | Changing from one leg to the next at a stop. |
| **Shared stop** | A stop served by more than one operator, where transfers between operators can happen. |
| **Scheduled trip** | One run of a vehicle along a route, with a time at each stop. |
| **Local time** | The time on the clock at a stop, in that stop's time zone. |
| **Platform time zone** | One setting that decides dates that belong to no stop, such as when a commission rate starts or a settlement period ends. |
| **Travel date** | The date on which a rider boards a leg, in the local time of the boarding stop. It can differ from the date on which the scheduled trip starts. |
| **Fare** | What an operator charges for one leg. |
| **Fare snapshot** | The fare recorded on a booking at the moment of purchase; later fare changes don't affect it. |
| **Commission / platform fee** | The percentage of each leg's fare the platform keeps. |
| **Ledger entry** | A permanent record of money owed to an operator or the platform for a booking. Never edited or deleted. |
| **Reversal** | A new ledger entry that cancels out an earlier one, e.g. after a refund. |
| **Settlement** | A periodic statement of what each operator is owed, built from its unsettled ledger entries. |
| **Reconciliation** | Checking that the ledger and the payments agree, to the cent. |
| **Idempotent** | Doing the same request twice has the same effect as doing it once (no double charge). |
| **Thin slice** | A small increment that works end to end through UI, API and database and can be demoed. |
| **MoSCoW** | Prioritisation into Must, Should, Could and Won't (this term). |
| **Acceptance criterion** | A Given/When/Then check that must pass for a requirement to count as done. |

## 10. Elicitation metrics

These track how requirements change over time. Pass 1 is the baseline.

| Pass | Date | Velocity (new requirements) | Volatility (changed requirements) | Total |
|---|---|---|---|---|
| 1 | 2026-10-09 | 59 | 0 (no earlier pass to change from) | 59 |
| 2 | 2026-12-21 | 0 | 16 re-sliced (S2 → S2a/S2b/S2c); no change to their text, priority or dependencies | 59 |
| 3 | 2026-12-22 | 0 | 1 changed (NET-03: a route has one mode, and can't repeat a stop twice in a row) | 59 |
| 4 | 2026-12-22 | 0 | 1 changed (NET-04: one time per stop, and trips may run past midnight) | 59 |
| 5 | 2026-12-23 | 1 (PLN-09: vehicle accessibility information) | 3 changed (NET-02: optional stop description; PLN-01: search today or a future date, and show the description; PLN-02: show the description) | 60 |
| 6 | 2026-12-24 | 6 (NFR-10 to NFR-13: sign-in security; NFR-14: backups; NFR-15: rider data retention and deletion) | 2 changed (NFR-07: now a Must, covers every screen, adds keyboard and screen reader checks; NFR-08: allows checks done by a person) | 66 |
| 7 | 2026-12-24 | 0 | 2 changed (PLN-03: a trip whose operator has no fare is not offered; PLN-05: the date that decides the fare is the one on which the rider boards the leg) | 66 |
| 8 | 2026-12-24 | 1 (PLN-10: a web address for each trip search) | 14 changed (NET-02: a time zone per stop; NET-04: the zone of a trip's times; PLN-01: the origin's local time; PLN-03, PLN-04: times in the local time of each stop; PLN-05: the date at the boarding stop; BKG-03, BKG-05: the travel date and local times; BKG-01: the same at checkout; BKG-01, BKG-02: no trip that has left can be bought; SET-01, SET-06, OPS-01, OPS-02: dates in the platform's time zone) | 67 |
| 9 | 2026-12-26 | 0 | 1 changed (NFR-10: a successful sign-in erases earlier failures) | 67 |

Pass 2 also retired constraint C3 and added goal G1. Neither is a backlog requirement, so they
aren't counted above. The reasons are in [decisions.md](decisions.md): D9 for pass 2, D13 for pass 3,
D14 for pass 4, D17 for pass 5, D18 for pass 6, D19 for pass 7, D21 for pass 8, D24 for pass 9. Pass 5 also
closed open questions Q4 and Q9, and pass 8 added and closed Q10. Q1 and Q6 were closed later without a new
pass (D27, D29), because the answers changed no requirement.

Later passes should record how many requirements were added and changed. Falling velocity and low
volatility are the signal that requirements are stable enough to design and build against.
