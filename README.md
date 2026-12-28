# SmartDesk Pro

DSA-driven IT incident management for a bank. Monitoring alerts and customer tickets flow through a **heap → greedy assignment → per-engineer priority queues → SLA clock → escalation** pipeline, and the Admin portal visualises every algorithm *live* on the real data.

```
smartdesk-pro/
├─ backend/    Java 21 · Spring Boot 3.3 · JWT · JPA · STOMP WebSocket   (port 8080)
│  └─ src/main/java/com/smartdesk/
│     ├─ dsa/        ← ALL algorithms, pure Java (no Spring) - read these for the viva
│     ├─ service/    SmartDeskEngine = the ticket lifecycle that owns the live heap + queues
│     ├─ web/        REST controllers          config/  security, websocket, demo data seeder
├─ frontend/   React 19 · Vite · Tailwind · Router · Axios · Recharts · RHF · Lucide   (port 5173)
└─ docker-compose.yml   optional PostgreSQL
```

## Run it

```bash
# 1. backend  (in-memory H2 by default - zero setup)
cd backend
mvn spring-boot:run

# 2. frontend (new terminal)
cd frontend
npm install
npm run dev          # open http://localhost:5173
```

PostgreSQL instead of H2: `docker compose up -d` then `mvn spring-boot:run -Dspring-boot.run.profiles=postgres`.

**Run only the algorithms (no Maven, no Spring)** - compiles `dsa/` and runs 51 self-checks incl. DP-vs-brute-force:
`cd backend && ./run-dsa-demo.sh`

## Architecture, rules and tests

- **[ARCHITECTURE.md](ARCHITECTURE.md)** - components, event bus, concurrency model, rules engine, decisions and known limitations, interview Q&A.
- **Business rules** (Admin -> *Business rules*): Zendesk-style triggers (react to ticket events) and automations (hourly or *Run now*), with a preview on any ticket. Tune automation limits with `smartdesk.automation.*` in `application.yml`.
- **Tests:** `cd backend && mvn test` (event bus, SLA clock, heap, queues, rules, and an end-to-end engine flow with in-memory repositories).
- **Algorithms only:** `cd backend && ./run-dsa-demo.sh`.

### Demo accounts (password shown; also listed on the login page)

| Role | Username | Password | Notes |
|---|---|---|---|
| Admin | `admin` | `admin123` | |
| Support agent | `agent` / `agent2` | `agent123` | Asha / Kiran |
| Engineer | `rahul` | `rahul123` | PAYMENTS, DATABASE · 4 yrs |
| Engineer (senior) | `priya` | `priya123` | CORE_BANKING, DATABASE, PAYMENTS · escalation target |
| Engineer | `amit` | `amit123` | NETWORK, INFRA |
| Engineer | `sneha` | `sneha123` | APPLICATION, SECURITY |
| Engineer (senior) | `vikram` | `vikram123` | SECURITY, NETWORK, CORE_BANKING, INFRA · escalation target |
| Engineer | `neha` | `neha123` | APPLICATION, PAYMENTS |
| Customer | `customer` / `ravi` / `meera` / `john` | `<username>123` | Anita / Ravi / Meera / John |
| Monitoring console | no login → `/monitoring` | | public |

### Demo console (Admin → first tab)
- **Dispatch mode → Manual step**: a new ticket stops in the global heap; press **Dispatch next** to run extract-max + greedy for one ticket and watch it enter the engineer's queue.
- **Pause clock / speed**: freeze the SLA clock while you explain (default speed is 1 = real SLAs).
- **Force SLA breach** (Admin → All incidents): fast-forwards *one* ticket past its SLA so the escalation engine fires immediately.

## Where each DSA topic lives

| # | Topic | Code | Used for in the real workflow | Complexity | See it in the UI |
|---|---|---|---|---|---|
| 1 | **Max-heap** (indexed) | `dsa/PriorityHeap.java` | Global heap of all *unassigned* tickets, ordered by priority score | insert/extract O(log n), update-key O(log n), rebuild O(n) | Admin → Algorithm visualization → *1 Heap* (tree + sandbox) |
| 2 | **Greedy** | `dsa/GreedyAssigner.java` | Best engineer per ticket: skill + workload + capacity + availability + experience (+senior bonus) | O(E) per ticket | *2 Greedy* score table |
| 3 | **Priority queue** | `PriorityHeap` again, one per engineer | Engineer's Queue; Resolve → `extractMax()` → In Progress | O(log n) | *3 Priority queues*, Engineer portal |
| 4 | **Graph (BFS / topological)** | `dsa/ServiceGraph.java` | Impact analysis: failing service → every dependant. Impact count feeds the priority score | O(V+E) | *4 Graph* |
| 5 | **Trie** | `dsa/Trie.java` | Knowledge-base prefix search (`upi` → 4 articles) | O(L+k) | *5 Trie*, Admin → Knowledge base |
| 6 | **LCS (DP)** | `dsa/LcsMatcher.java` | Similar-incident finder (shown in every ticket) | O(m·n) | *6 LCS* with the DP table |
| 7 | **0/1 knapsack (DP)** | `dsa/ShiftOptimizer.java` | Best subset of an engineer's queue that fits the remaining shift | O(n·W) | *7 DP* (30/60/15/90 in 120 min example) + Engineer portal |
| – | **SLA engine** | `dsa/SlaEngine.java`, `PriorityScorer.java` | Remaining = Target − Elapsed; ≤ 0 ⇒ escalate | O(1) | *SLA engine* tab |
| – | Rule-based NLP | `dsa/RuleBasedPredictor.java` | Category, service, application, location, severity, SLA, team | O(rules·kw) | Customer & Agent forms |

**Priority score** = severity base (1000/600/300/100) + SLA urgency (up to 400, grows as the SLA burns) + 25 × impacted downstream services + 250 × escalation level. Because urgency grows with time, an old Sev-3 eventually overtakes a fresh Sev-2 (no starvation) - the heap is re-heapified (Floyd, O(n)) every 3 s.

**Ticket lifecycle** (`service/SmartDeskEngine.java`): Monitoring / Customer / Agent → incident created → prediction → severity → SLA → **global heap** → **greedy** → **engineer priority queue** → In Progress → Resolved → Closed; or **SLA breached → escalation** (priority +250, notify admin & engineer, return to heap for a **senior engineer**, escalation log) → resolved. Every step writes an audit line (ticket timeline) and an algorithm log line streamed to the Admin portal over WebSocket.

The customer never sees or supplies **priority** - that belongs to the heap.

## 8-minute viva demo script

Open **two browser windows**: Admin (`admin`) on *Algorithm visualization*, and the public **/monitoring** console.

1. **Monitoring console** - alerts from Splunk / Prometheus / Grafana / AppDynamics appear every 5-10 s. Tick *Auto-forward* (or click *Forward to SmartDesk*) → an incident is created.
2. **Heap tab** - the new ticket appears in the heap tree; show the root = highest score. Use the **heap sandbox** (`40, 15, 70, 25, 90`) to show sift-up step by step.
3. **Greedy tab** - the score table, CHOSEN engineer, and why (skill 40 + workload + capacity + …). Pick team `NETWORK` / Sev-1 / escalation 1 to show the senior bonus.
4. **Priority queues tab** - each engineer's queue. Log in as `rahul` in another window → **Resolve** → watch In Progress → Completed → Queue[0] → In Progress, and the queue tab update live.
5. **Customer** (`customer`) - type *"UPI timeout on payment gateway in Pune"*: live prediction (category, service, application, location, Sev, SLA) - no priority. Submit → it lands in the heap and is assigned instantly. Chat with the agent, attach a screenshot.
6. **Graph tab** - choose *Customer Database* (BFS lights up Core Banking → UPI → Mobile Banking…) and explain how impact raises priority. Reverse BFS = root-cause candidates.
7. **Trie tab** - type `u`, `up`, `upi` and watch the path/matches shrink; compare with a LIKE scan.
8. **LCS tab** - compare two sentences, show the DP table and the highlighted back-track path; show "94 % match"-style similar incidents on any ticket.
9. **DP tab** - 30/60/15/90 with 120 min: FIFO finishes 2, DP finishes 3.
10. **SLA / escalation** - Analytics → *+15 tickets (overload test)*; press **Force SLA breach** on a queued ticket (or raise the speed): watch SLA engine tab turn BREACHED, an `ESCALATION` log line, the ticket jump to a senior engineer, and admin / engineer notifications (bell icon). Change the clock speed in Analytics → *SLA clock speed*.

## API cheat-sheet

| Area | Endpoints |
|---|---|
| Auth | `POST /api/auth/login`, `/register`, `GET /api/auth/me` |
| Monitoring (public) | `GET /api/monitoring/alerts`, `POST /generate`, `POST /alerts/{id}/forward`, `GET/POST /settings` |
| Customer | `POST /api/customer/incidents` (multipart: title, description, file?) |
| Shared | `GET /api/incidents`, `/api/incidents/{id}`, `/{id}/similar`, `POST /{id}/notes`, `POST /api/predict`, `GET/POST /api/chat/{id}`, `GET /api/notifications`, `GET /api/knowledge?q=` |
| Agent | `GET /api/agent/customers?q=`, `POST /api/agent/incidents`, `PUT /{id}`, `POST /{id}/escalate`, `POST /{id}/close` |
| Engineer | `GET /api/engineer/board`, `POST /incidents/{id}/resolve`, `/escalate`, `POST /availability`, `GET /optimize` |
| Admin | `/api/admin/incidents`, `/workloads`, `/analytics`, `/users`, `/knowledge`, `/reports/{daily|weekly|monthly}` (+`/export?format=pdf|xlsx`), `/settings`, `/seed` |
| Algorithms | `/api/algo/heap`, `/queues`, `/greedy`, `/graph`, `/graph/impact`, `/trie`, `/lcs/compare`, `/lcs/similar`, `/dp`, `POST /dp/custom`, `POST /heap/sandbox`, `/sla`, `/logs` |
| WebSocket (STOMP, `/ws`) | `/topic/alerts`, `/topic/incidents`, `/topic/tick`, `/topic/algo`, `/topic/chat/{id}`, `/topic/notifications/{userId}` |

## Design notes (good viva answers)

- **Database = source of truth; heap and queues = in-memory indexes** rebuilt at start-up (`engine.rebuild()`), so a restart loses nothing. All mutators of the engine are `synchronized`, so the structures are touched by one thread at a time.
- **Indexed heap**: a `HashMap id → array position` makes `update-key` and `remove(id)` O(log n) - needed when a ticket's severity changes or it is escalated.
- **Time scale**: `smartdesk.time-scale` (default 1 = real SLAs). The Demo console can pause the clock, speed it up, or fast-forward a single ticket.
- **Rule-based prediction, not ML**, on purpose: the focus is data structures; the keyword rules are in `RuleBasedPredictor` and are easy to explain.
- Security: stateless JWT; roles ADMIN / SUPPORT_AGENT / ENGINEER / CUSTOMER enforced in `SecurityConfig` and per-ticket ownership checks. The monitoring console and uploaded files (random UUID names) are public by design.


## Routing strategies and the simulator (new)

The heap decides **which ticket goes next**; a pluggable **strategy** decides **who receives it** (`dsa/RoutingStrategies.java`):

| Strategy | Idea |
|---|---|
| Round robin | take turns among eligible agents |
| Most spare capacity | eligible agent with the most free slots, ties to whoever waited longest (how Zendesk describes omnichannel routing) |
| Smart score | this project's greedy scorer, with seniors reserved for escalations |

Switch it live in Admin -> Demo console. **Admin -> Algorithm visualization -> Routing comparison** replays one random ticket stream
through every configuration (`dsa/RoutingSimulator.java`) and reports wait time, SLA breaches, skill mismatches and load spread,
together with the assumptions the numbers depend on. Findings so far (480 min, 6 engineers, 20 seeds): the smart score is **not**
always best; at moderate load "most spare capacity" waits less on average, and reserving seniors for escalations costs Sev-1/2 speed
when no escalations occur. That trade-off is the interview story, not a flaw to hide.

## Zendesk-style ticket fields (new)
Status shown as New / Open / Pending / On-hold / Solved / Closed (derived from the internal state; Pending and On-hold are set by
an agent), Priority Urgent / High / Normal / Low (derived from severity), Type (Question / Incident), Tags. The SLA clock keeps
running while a ticket is Pending (a documented simplification).
