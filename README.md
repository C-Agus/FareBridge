# FareBridge

One app that plans trips across independent transit operators, sells a single ticket for the
whole trip, and splits the fare among the operators whose services the rider used, in an
append-only ledger that reconciles to the cent.

**Status:** requirements and design are done (59 requirements in thin, end-to-end slices).
Implementation is starting with slice S0. Built with an AI coding agent (Claude) under human
review: every change is an issue, a branch and a pull request that the owner reviews and merges.

**Origin:** FareBridge began as a CEN4020 Software Engineering project at Florida State University
(Fall 2026), where the requirements backlog in this repository was produced. It continues here as
a personal portfolio project.

## The problem

Getting around a town often means using several independent providers — a city bus, a private
shuttle, a demand-response van — each with its own schedule, app and ticket. A trip that needs two
of them means planning the transfer by hand and paying twice. This platform puts them in one place:
search once, pay once, and let the platform pay each operator its share.

## Planned stack

| Tier | Technology | Responsibility |
|---|---|---|
| Client | React + TypeScript | Rider app (search, checkout, tickets), operator portal, admin views |
| API | Java + Spring Boot | Authentication and roles, trip planning, booking, fare calculation, revenue split, settlement |
| Database | PostgreSQL | Operators, stops, routes, schedules, fares, bookings, payments, ledger, settlements |

## Backlog at a glance

59 requirements from the first elicitation pass, organised into **thin slices**: increments that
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
Given/When/Then acceptance criteria that will become automated tests.

## What's in this repository

| Path | Contents |
|---|---|
| [`docs/backlog.md`](docs/backlog.md) | The backlog: every requirement with its metadata, grouped by slice |
| [`docs/dependencies.md`](docs/dependencies.md) | Dependency graphs between slices and between requirements, critical path, build order |
| [`docs/elicitation.md`](docs/elicitation.md) | Problem, stakeholders, business processes, scope, assumptions, open questions, glossary |
| [`docs/decisions.md`](docs/decisions.md) | Decision log |
| [`backlog/requirements.yaml`](backlog/requirements.yaml) | Source of truth for the backlog |
| [`backlog/backlog.csv`](backlog/backlog.csv) | Flat export of the backlog |
| [`tools/build_backlog.py`](tools/build_backlog.py) | Validates the backlog and generates the docs and CSV |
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
