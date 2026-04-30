# Research: Flight Training Scheduler

**Branch**: `001-flight-training-scheduler` | **Date**: 2026-04-30

## Decision 1 — Ollama Model Provider Configuration

**Decision**: Configure Ollama via `application.conf` using the `model-provider = ollama` property; use `model-name = "llama3.1:8b"` and default `base-url = "http://localhost:11434"`.

**Rationale**: The Akka SDK has a first-class Ollama provider (`akka.javasdk.agent.ollama`). Using the configuration approach is preferred over hard-coding `ModelProvider.ollama()` in code, keeping the agent class clean and provider-switchable. The default base URL matches Ollama's default port.

**Config block**:
```hocon
akka.javasdk.agent {
  model-provider = ollama
}
akka.javasdk.agent.ollama {
  provider = "ollama"
  base-url = "http://localhost:11434"
  model-name = "llama3.1:8b"
  response-timeout = 2m
}
```

**Alternatives considered**: Hard-coding `ModelProvider.ollama()` in the agent — rejected because it violates the "prefer default in config" convention from AGENTS.md.

---

## Decision 2 — Structured Response Strategy for Ollama Agent

**Decision**: Use `responseAs(ConditionsReport.class)` (not `responseConformsTo`) for the `FlightConditionsAgent`, and include explicit JSON format instructions in the system message.

**Rationale**: `responseConformsTo` requires native JSON-schema support, available only in OpenAI and Google Gemini. Ollama/llama3.1:8b does not expose this; `responseAs` falls back to prompt-instructed JSON parsing which works with any model. The system message must explicitly describe the required JSON structure.

**Alternatives considered**: `responseConformsTo` — rejected because it is only reliable with models that expose JSON-schema constraints natively.

---

## Decision 3 — Conditional Approval Semantics in ConditionsReport

**Decision**: `ConditionsReport.meetsRequirements()` uses three states: `true` (full approval), `false` (rejection), `null` (conditional approval — too far in future to predict). The booking endpoint treats both `true` and `null` as "proceed"; only `false` blocks the booking.

**Rationale**: The `Boolean` (boxed, nullable) type of `meetsRequirements` already encodes three states. This maps cleanly to the three outcomes required by FR-007/FR-008 without adding extra fields. The agent's system message instructs it to return `null` when the slot is beyond a reliable forecast horizon (e.g., > 10 days from today).

**Alternatives considered**: A separate `conditional` boolean field — rejected as over-engineering; the nullable Boolean is sufficient and already in the scaffold.

---

## Decision 4 — Future Slot Validation

**Decision**: Parse the `YYYY-MM-DD-HH` slot ID in the `FlightEndpoint.createBooking()` handler using `LocalDateTime`, compare against `LocalDateTime.now()`, and reject with HTTP 400 if the slot is in the past. This check is NOT duplicated in the entity.

**Rationale**: The endpoint is the API boundary (per AGENTS.md "Only validate at system boundaries"). The entity receives only valid, pre-validated booking commands. The entity does not need to know about the concept of "now" — that is a boundary concern.

**Alternatives considered**: Validating in the entity — rejected because entities should not hold cross-cutting validation that belongs at the boundary. Time-based checks in entities also make testing harder.

---

## Decision 5 — BookingSlotEntity: Three Events per Booking/Cancellation

**Decision**: `bookSlot` persists exactly three `ParticipantBooked` events (one per participant: student, instructor, aircraft) in a single `effects().persist(List.of(...))` call. `cancelBooking` similarly persists three `ParticipantCanceled` events.

**Rationale**: The `BookingEvent` model is participant-centric — each booking event carries one `(slotId, participantId, participantType, bookingId)` tuple. Emitting three events per booking allows the `SlotToParticipantConsumer` to fan out to three independent `ParticipantSlotEntity` instances without complex batching.

**Alternatives considered**: A single composite "booking confirmed" event — rejected because it would require the consumer to decompose the event and perform three separate lookups to determine participant types, adding complexity without benefit.

---

## Decision 6 — ParticipantSlotsView Row Lifecycle

**Decision**: View rows follow this lifecycle keyed on `{slotId}-{participantId}`:
- `MarkedAvailable` → `effects().updateRow(new SlotRow(..., null, "available"))`
- `UnmarkedAvailable` → `effects().deleteRow()`
- `Booked` → `effects().updateRow(rowState().withBookingId(bookingId).withStatus("booked"))` (or recreate full row)
- `Canceled` → `effects().deleteRow()`

**Rationale**: After cancellation and after unmarking, the participant has no relevant state for that slot — the row should not exist. This ensures the `available` and `booked` query results are always clean and correct.

**Alternatives considered**: Keeping rows with a `"canceled"` status — rejected because the spec says cancellations remove the participant from the booked list entirely, and no query needs to retrieve canceled slots.

---

## Decision 7 — View Query Design

**Decision**: Two queries in `ParticipantSlotsView`:
1. `getSlotsByParticipantAndStatus(ParticipantStatusInput)` — used by the endpoint for `GET /flight/slots/{participantId}/{status}`:
   ```sql
   SELECT * AS slots FROM slot_rows WHERE participant_id = :input.participantId AND status = :input.status
   ```
2. `getSlotsByParticipant(String)` — utility query (all statuses):
   ```sql
   SELECT * AS slots FROM slot_rows WHERE participant_id = :participantId
   ```

**Rationale**: The endpoint routes both `/available` and `/booked` to the same parameterized query. The view table name `slot_rows` is derived from the `SlotRow` class name by Akka's naming convention.

---

## Decision 8 — Agent Invocation Location

**Decision**: The `FlightConditionsAgent` is invoked inside `FlightEndpoint.createBooking()` using `componentClient.forAgent().inSession(UUID.randomUUID().toString()).method(FlightConditionsAgent::query).invoke(slotId)`. The agent call precedes the entity booking call.

**Rationale**: The endpoint orchestrates the booking flow: validate → check conditions → book entity. The agent is stateless for this use case (no session memory needed across calls), so a fresh UUID session per request is appropriate.

**Alternatives considered**: Calling the agent from inside the entity — rejected because entities must not inject `ComponentClient` (AGENTS.md critical rule: "Inject ComponentClient into Entities and Views → NOT allowed").

---

## Decision 9 — Ollama Prerequisite

**Decision**: Document as an operational prerequisite that Ollama must be running locally with `llama3.1:8b` pulled (`ollama pull llama3.1:8b`) before starting the service. No startup-time validation is added to the code.

**Rationale**: YAGNI (constitution principle IV). Akka's Ollama integration will surface a connection error at the first agent call if Ollama is not running — this is sufficient feedback for a development environment.
