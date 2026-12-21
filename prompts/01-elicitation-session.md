# Session 1 — initial elicitation

Prompts 3 and 4 are quoted verbatim; prompts 1 and 2 are summarised. The model's replies are summarised; the full
outputs are the files in this repository.

## Prompt 1 — the assignment and the idea

**Prompt (summarised):** the course assignment asked for an LLM-produced backlog representing an
initial pass of requirements elicitation, with requirements tagged with metadata and
dependencies identified, submitted as a repository. The product owner asked to draft how the
idea would flow before any repository was created, to check it was a valid and valuable
application, and how it could be built as a full-stack application with PostgreSQL, Java and React.

**Context given to the model:** the Assignment 1 answer — a MaaS integration platform connecting
independent transit providers, planning trips across modes, and splitting revenue among operators
when a ride uses more than one service; motivated by helping people reach jobs, doctors, family
and school; scaled down to a small town with few operators.

**Model output (summary):** mapped the idea onto the three tiers; described the five-step flow
(operators onboard → rider searches → rider pays once → fare split in the ledger → operators see
payouts); identified the revenue split as the centrepiece; proposed scoping (seeded operators for
one small town, mock payments, timetable search capped at two transfers); proposed the repository
layout and a requirement format with metadata, dependencies and acceptance criteria.

## Prompt 2 — sketches and stack review

**Prompt (summarised):** asked for very simple sketches of what the application would look like,
and whether PostgreSQL, Java and React are solid choices overall, given how widely they are used.

**Model output (summary):** four wireframes (rider search, itineraries, checkout with "where your
fare goes", operator payouts — see `docs/wireframes/` and `docs/elicitation.md` §8); confirmed the
stack with 2025 Stack Overflow survey figures, noting that React is a library rather than a
language, and recommending Spring Boot and TypeScript.

## Prompt 3 — AI-driven development

> I understand that risk; however, that's the reason for two things. 1) The idea of this class's project is to use AI/LLM to not only structure the backlog, like we are asked to do in Assignment 2, but also to develop the project. 2) tied to part of what i previously said, but since I am not the one physically developing the project, and moreso supervising kind of how AI is being used in the workplace nowadays, then it's more feasible to accomplish the scope(s). Thoughts?

**Model output (summary):** agreed the scope is feasible; said the bottleneck moves from writing
code to reviewing it; recommended pull-request review, acceptance criteria written as automated
tests, a prompt and decision log, CI on every pull request, and building one thin slice end to end
first.

## Prompt 4 — build the backlog

> That approach seems to cover all that is necessary and covers it thoroughly, ensure that you identify the dependencies between those thin slices while building the backlog/assignment 2 requirements. Do you need for me to create the repository first?

**Instructions the model worked to:**

1. Produce an initial-pass backlog for the MaaS platform, following the course's requirements
   guidance: functional requirements stated as actions with inputs and outputs, non-functional
   requirements measurable and categorised, user stories for user-facing features.
2. Tag every requirement with type, category, priority (MoSCoW), slice, epic, actor, source
   stakeholder, layers, size, dependencies and Given/When/Then acceptance criteria.
3. Organise requirements into thin, end-to-end slices and identify dependencies both between
   requirements and between slices.
4. Record scope, assumptions, open questions and a glossary.
5. Validate the dependency graph automatically.

**Model output:** `backlog/requirements.yaml` (59 requirements across 6 slices plus an unscheduled
backlog), the generated `docs/backlog.md`, `docs/dependencies.md` and `backlog/backlog.csv`,
`docs/elicitation.md`, `docs/decisions.md`, and `tools/build_backlog.py`.
