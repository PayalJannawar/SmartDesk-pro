# SmartDesk Pro - architecture

A ticketing / incident system in the style of Zendesk, built around real data structures. This file explains how it is put together, why, and where it stops. Everything here is something the code actually does; where something is my own design and not Zendesk's documented behaviour, it says so.

## 1. Components

```mermaid
flowchart LR
  UI[React app] -->|REST + JWT| API[Controllers]
  UI <-->|STOMP WebSocket| WS[(/topic/*)]
  API --> SVC[IncidentService / queries]
  SVC -->|commands| ENG[SmartDeskEngine<br/>WRITE SIDE, one lock]
  ENG --> Q[DispatchQueues<br/>global heap + per-engineer queues]
  ENG --> CLK[SlaClock]
  ENG -->|facts| BUS[EventBus<br/>sync, ordered]
  ENG --> AUD[AuditService<br/>history + algorithm log]
  BUS --> NOTE[NotificationSubscriber]
  BUS --> LIVE[LiveFeedSubscriber]
  BUS --> RULES[RuleService<br/>triggers]
  SCHED[AutomationScheduler hourly] --> RULES
  RULES -->|actions| ENG
  ENG --> DB[(PostgreSQL / H2)]
  QRY[EngineQueries<br/>READ SIDE] --> ENG
  API --> QRY
```

| Package | Contents | Spring? |
|---|---|---|
| `dsa/` | PriorityHeap, GreedyAssigner, RoutingStrategies, PriorityScorer, SlaEngine, SlaClock, DispatchQueues, Trie, LCS, ShiftOptimizer, ServiceGraph, predictor | no |
| `event/` | EventBus, TicketEvent, TicketSnapshot, EventContext, EventType | no |
| `rules/` | Rule, Condition, Action, RuleEngine (triggers), AutomationRunner, RuleValidator, DefaultRules | no |
| `service/` | SmartDeskEngine, EngineQueries, AuditService, subscribers, RuleService, schedulers, IncidentService | yes |
| `web/`, `repo/`, `model/`, `config/`, `security/` | REST, JPA, wiring, JWT | yes |

Rule of the design: **everything that makes a decision is plain Java and unit tested without a database or Spring.** Spring only wires it and persists it.

## 2. Ticket lifecycle

`Created -> global heap -> strategy picks an engineer -> engineer's priority queue -> In progress -> Solved -> Closed`

- Priority belongs to the system, never to the customer: `score = severity base + SLA burn + 25 x impacted services + 250 x escalation level`.
- The heap decides **which ticket goes next**; the routing strategy (round robin / most spare capacity / smart) decides **who gets it**.
- SLA breach (`target - elapsed <= 0`) escalates once: priority up, ticket marked breached, and the ticket moves to a senior engineer if one has capacity (otherwise it keeps top priority and waits).
- Zendesk vocabulary is a mapping on top (`TicketVocabulary`): New / Open / Pending / On-hold / Solved / Closed and Low / Normal / High / Urgent.

## 3. Concurrency model

- One writer: every state-changing engine method is `synchronized`. Events are published **while the lock is held**, so subscribers see changes in the order they happened.
- Read side (`EngineQueries`) and rule runs go through `engine.exclusive(...)`, so they see a consistent state.
- `dispatch()` has a re-entrancy guard: a rule reacting to an event published mid-pass only requests one more pass, it never starts a nested one.
- The database is the source of truth. Heap and queues are an index in memory, rebuilt at start-up by `rebuild()`. `GET /api/admin/consistency` checks the invariant "an open ticket is in exactly one place".
- Scale answer: this is a **single-node** design. To scale out, shard the engine by team or tenant (each shard has its own lock and queues) or move the queues into Redis sorted sets with per-shard ownership. I have not built that.

## 4. Event bus - what it guarantees and what it does not

Guarantees: subscribers in registration order; a failing subscriber is isolated (reported, others still run); events published from inside a subscriber are queued and handled breadth-first after the current event reached everybody (deterministic, no deep recursion); a chain deeper than 8 is cut and counted.

Does **not** guarantee: durability. Delivery is in-process and at-most-once. If the JVM dies after the database commit but before delivery, the event is lost. The production answer is a transactional outbox (write the event in the same transaction, a relay publishes it). The audit trail is written directly by the engine, not through the bus, so it cannot be lost because of a subscriber.

## 5. Business rules (Zendesk-style)

- **Triggers** run on ticket events (created, updated, assigned, solved, escalated ...). Conditions: `all` must be true, and if `any` is given at least one must be true. Rules run in position order; each rule re-reads a fresh snapshot, so it sees what earlier rules changed.
- **Automations** run hourly (or "Run now") over tickets. They must contain a time condition (`hours_since_created / hours_since_solved`) and must cancel their own condition (add the tag they test for, close the solved ticket) or test an exact hour (`is N`). Limits per run: 1000 matches per rule, 100 updates (configurable, `smartdesk.automation.*`); a hit limit is reported and the rest is picked up next run.
- A condition on a value that does not exist (e.g. `hours_since_solved` on an unsolved ticket) is false.
- Preview ("dry run") explains each condition for a ticket and changes nothing.
- **Loop protection (my own design):** a rule fires at most once per ticket per causal chain, plus the bus depth cap of 8. Rules only act on the triggering ticket, so chains end. Zendesk does not document this mechanism; I do not claim it matches Zendesk.
- **Verified against Zendesk's public documentation:** the six ticket statuses, four priorities, triggers being event-driven, automations running hourly and having to nullify their own condition, per-run limits existing, "most spare capacity" and round robin as assignment options. **Not** from Zendesk docs: the exact limit numbers I use, trigger loop protection, SLA timing while Pending.

## 6. Data structures and why

| Need | Structure | Cost |
|---|---|---|
| Next most urgent ticket | indexed binary max-heap | insert/extract O(log n) |
| Re-score after SLA time passed | update by id via index map; Floyd rebuild after drift | O(log n) / O(n) |
| Per-engineer work | one heap per engineer + in-progress slot | O(log k) |
| Who gets the ticket | greedy scoring over engineers | O(e) per ticket |
| Blast radius of an outage | BFS over service dependency graph | O(V+E) |
| Shift planning | knapsack DP | O(n x W) |
| Search suggestions / similar tickets | Trie / LCS | O(len) / O(m x n) |

Starvation: the SLA term grows with age, so an old low-severity ticket overtakes fresh ones - but urgency is capped, so a Sev-4 never overtakes a fresh Sev-1 (tested).

Routing simulator result (honest): round robin has the worst average wait; most-spare-capacity has the best average wait at moderate load; priority ordering gives the best Sev-1/2 wait; the smart strategy spreads load most fairly. No strategy wins everything.

## 7. Decisions and known limitations

| Topic | Decision / limitation |
|---|---|
| Optimistic locking | Not used: the single engine lock is the only writer, and adding a version column to an existing database risks old rows. With several nodes it would be required. |
| Pagination | Not implemented; list endpoints return the latest N. Fine for a demo, not for production volume. |
| Prediction engine | Rule-based keyword/Trie/LCS matching. It is **not** machine learning and is not called AI. |
| Tenancy | One organisation. The bank is the template (`DefaultRules`, teams, services); making it generic means moving teams/services/SLA/rules into per-workspace configuration. |
| Not built | macros, views, per-policy SLA (first reply / next reply), multi-tenant workspaces, Docker/deployment (explicitly out of scope). |
| Verified here | pure Java and the engine with in-memory repositories (61 tests). The Spring/JPA wiring and the React app were compiled against stubs / parsed, **not** run against a real database in my environment - run `mvn test` and `mvn spring-boot:run` on your machine. |

## 8. Making it generic

Everything bank-specific lives in data: engineers' skills, `teams`, services + dependencies (graph), SLA targets (`sla_rule` table), and rules (`business_rules`). A new customer = new seed data + their own rules, not new code. The remaining bank-specific parts are the seed data and the severity wording.

## 9. Tests

`cd backend && mvn test` runs: EventBus (order, isolation, breadth-first, depth cap, chain state), SlaClock (scale, pause, rebase), DispatchQueues (invariants), PriorityHeap (randomised vs sorted order), scoring and SLA, RuleEngine (conditions, order, loop protection), AutomationRunner (limits, dry run, idempotence), RuleValidator, DefaultRules, and EngineFlowTest (real engine + bus + in-memory repositories: journey, priority order, capacity, escalation to senior, waiting for senior, rules reacting, rebuild, pause/speed, SLA warning, 150 random operations keeping the queue invariants).

## 10. Interview Q&A

- **Why a heap and not `ORDER BY`?** The next-ticket decision happens on every event; the heap gives O(log n) with in-memory state, the database stays the source of truth and the heap is rebuilt from it.
- **What if the server restarts?** `rebuild()` recreates heap and queues from open tickets.
- **Two requests at once?** One engine lock serialises writes; subscribers run inside it, in order.
- **Can a rule loop forever?** No: once per ticket per chain, depth cap 8; automations must cancel their own condition. Tested, including a mutation test with the guard removed.
- **Why events?** The engine states facts; notifications, live feed and rules react. Adding a reaction needs no change to the engine.
- **What would you change to scale?** Shard by team/tenant, outbox for durable events, optimistic locking, pagination.
- **Is the prediction AI?** No - rule-based matching.
