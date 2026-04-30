# Implementation Plan: Flight Training Scheduler

**Branch**: `001-flight-training-scheduler` | **Date**: 2026-04-30 | **Spec**: [spec.md](spec.md)
**Input**: Feature specification from `/specs/001-flight-training-scheduler/spec.md`

## Summary

Implement the full backend for a flight school scheduling system using Akka SDK. Six components must be built over a provided domain layer: a `BookingSlotEntity` (Event Sourced) as the system of record for time slots, a `FlightConditionsAgent` that uses a local Ollama `llama3.1:8b` model to holistically evaluate weather conditions before confirming bookings, a `ParticipantSlotEntity` (Event Sourced) for per-participant slot state, a `ParticipantSlotsView` for querying by participant and status, a `SlotToParticipantConsumer` that fans out booking events to participant entities, and a `FlightEndpoint` exposing all six REST routes. Domain objects are pre-supplied and must not be modified.

## Technical Context

**Language/Version**: Java 21  
**Primary Dependencies**: Akka SDK 3.5.6 (akka-javasdk-parent)  
**Storage**: Akka event journal (built-in, no external database)  
**Testing**: JUnit 5, Akka TestKit (`EventSourcedTestKit`, `TestKitSupport`)  
**Target Platform**: Local JVM (Linux x86_64)  
**Project Type**: Event-driven web service  
**LLM Provider**: Ollama (local) — `llama3.1:8b` at `http://localhost:11434`  
**Performance Goals**: Availability ops < 1s; booking (incl. agent) < 30s; view queries < 5s after state change  
**Constraints**: No external cloud API keys; Ollama must be running locally with model pulled  
**Scale/Scope**: Single-service, development/certification environment  

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-checked after Phase 1 design.*

| Principle | Status | Notes |
|-----------|--------|-------|
| I. Akka SDK First | ✓ PASS | All state via Entities, queries via Views, fan-out via Consumer, LLM via Agent |
| II. Domain independence | ✓ PASS | Domain objects (`Timeslot`, `Participant`, `BookingEvent`) have no Akka imports |
| II. API isolation | ✓ PASS | `FlightEndpoint` defines `BookingRequest`/`AvailabilityRequest`; returns API types |
| II. Single responsibility | ✓ PASS | Each component has one clear purpose |
| II. Descriptive naming | ✓ PASS | All names are domain-aligned (no `Manager`, `Service`, `Event` unqualified) |
| III. Test coverage | ✓ PASS | Plan includes unit + integration tests for each component |
| IV. Simplicity (YAGNI) | ✓ PASS | No extra abstractions; no startup health-check for Ollama |

**No violations. Gate cleared.**

## Project Structure

### Documentation (this feature)

```text
specs/001-flight-training-scheduler/
├── plan.md              ← this file
├── research.md          ← Phase 0 decisions
├── data-model.md        ← Phase 1 entity/event/view definitions
├── contracts/
│   └── http-api.md      ← HTTP API contracts
└── tasks.md             ← Phase 2 output (/akka:tasks command)
```

### Source Code (repository root)

```text
src/
├── main/
│   ├── java/io/example/
│   │   ├── api/
│   │   │   └── FlightEndpoint.java          ← HTTP endpoint (implement)
│   │   ├── application/
│   │   │   ├── BookingSlotEntity.java        ← ESE (implement)
│   │   │   ├── FlightConditionsAgent.java    ← Agent (implement)
│   │   │   ├── ParticipantSlotEntity.java    ← ESE (implement)
│   │   │   ├── ParticipantSlotsView.java     ← View (implement)
│   │   │   └── SlotToParticipantConsumer.java ← Consumer (implement)
│   │   └── domain/
│   │       ├── BookingEvent.java             ← PROVIDED (do not modify)
│   │       ├── Participant.java              ← PROVIDED (do not modify)
│   │       └── Timeslot.java                ← PROVIDED (do not modify)
│   └── resources/
│       └── application.conf                  ← Create: Ollama model config
└── test/
    └── java/io/example/
        ├── application/
        │   ├── BookingSlotEntityTest.java         ← Unit test (EventSourcedTestKit)
        │   ├── ParticipantSlotEntityTest.java     ← Unit test (EventSourcedTestKit)
        │   └── ParticipantSlotsViewIntegrationTest.java ← Integration test
        └── api/
            └── FlightEndpointIntegrationTest.java ← Integration test (httpClient)
```

**Structure Decision**: Single Maven project with the existing `io.example` package hierarchy. Source layout follows the Akka SDK convention of `domain` → `application` → `api` with no cross-layer dependencies in the domain layer.

---

## Component Implementation Guide

### 1. `application.conf` (new file)

Configure Ollama as the default agent model provider:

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

---

### 2. `BookingSlotEntity`

**`applyEvent(BookingEvent)`** — route each event to the appropriate `Timeslot` method:
- `ParticipantMarkedAvailable` → `currentState().reserve(event)`
- `ParticipantUnmarkedAvailable` → `currentState().unreserve(event)`
- `ParticipantBooked` → `currentState().book(event)`
- `ParticipantCanceled` → `currentState().cancelBooking(event.bookingId())`

**`markSlotAvailable(MarkSlotAvailable)`**:
- Persist `new BookingEvent.ParticipantMarkedAvailable(entityId, cmd.participant().id(), cmd.participant().participantType())`
- Reply `Done`

**`unmarkSlotAvailable(UnmarkSlotAvailable)`**:
- Persist `new BookingEvent.ParticipantUnmarkedAvailable(entityId, cmd.participant().id(), cmd.participant().participantType())`
- Reply `Done`

**`bookSlot(BookReservation)`**:
- Validate: `currentState().isBookable(studentId, aircraftId, instructorId)` — error if false
- Persist list of 3 events: `ParticipantBooked` for student, aircraft, instructor (use `effects().persist(List.of(e1, e2, e3))`)
- Reply `Done`

**`cancelBooking(String bookingId)`**:
- Validate: `currentState().findBooking(bookingId).isEmpty()` — error if empty
- Persist list of 3 events: `ParticipantCanceled` for each entry from `findBooking(bookingId)`
- Reply `Done`

**`getSlot()`**:
- `effects().reply(currentState())`

---

### 3. `FlightConditionsAgent`

**System message** must instruct the model to:
1. Evaluate flight conditions for the given `YYYY-MM-DD-HH` time slot
2. Assess temperature, precipitation, turbulence, and wind holistically
3. Call `getWeatherForecast` tool to get forecast data before evaluating
4. Return `null` for `meetsRequirements` if the slot is more than 10 days in the future
5. Return response as JSON: `{"timeSlotId": "...", "meetsRequirements": true|false|null}`

**`query(String timeSlotId)`**:
```java
return effects()
    .systemMessage(SYSTEM_MESSAGE)
    .userMessage("Evaluate flight conditions for time slot: " + timeSlotId)
    .responseAs(ConditionsReport.class)
    .thenReply();
```
Use `responseAs` (not `responseConformsTo`) — Ollama does not support JSON-schema enforcement natively.

**`getWeatherForecast(String timeSlotId)`**:
- Parse month/hour from slot ID to produce deterministic simulated weather
- Return a descriptive string covering temperature (°C), wind (km/h), precipitation (mm), turbulence level
- Design scenarios: summer mornings tend to be clear (approve), winter evenings tend to be stormy (reject)

---

### 4. `ParticipantSlotEntity`

**`emptyState()`**: return `null` (valid for ESE)

**`applyEvent(Event)`** — must NOT return null:
- `MarkedAvailable` → `new State(slotId, participantId, participantType, "available", "")`
- `UnmarkedAvailable` → `new State(slotId, participantId, participantType, "removed", "")`
- `Booked` → `new State(slotId, participantId, participantType, "booked", bookingId)`
- `Canceled` → `new State(slotId, participantId, participantType, "canceled", bookingId)`

**Each command handler**: persist the corresponding event, reply `Done.done()`

---

### 5. `ParticipantSlotsView`

**`onEvent(ParticipantSlotEntity.Event)`** in `ParticipantSlotsViewUpdater`:
```java
return switch (event) {
  case MarkedAvailable e -> effects().updateRow(
      new SlotRow(e.slotId(), e.participantId(), e.participantType().name(), "", "available"));
  case UnmarkedAvailable e -> effects().deleteRow();
  case Booked e -> effects().updateRow(
      new SlotRow(e.slotId(), e.participantId(), e.participantType().name(), e.bookingId(), "booked"));
  case Canceled e -> effects().deleteRow();
};
```

**`getSlotsByParticipantAndStatus(ParticipantStatusInput input)`**:
```java
@Query("SELECT * AS slots FROM slot_rows WHERE participant_id = :input.participantId AND status = :input.status")
```

**`getSlotsByParticipant(String participantId)`**:
```java
@Query("SELECT * AS slots FROM slot_rows WHERE participant_id = :participantId")
```

---

### 6. `SlotToParticipantConsumer`

**`onEvent(BookingEvent event)`**:
```java
String id = participantSlotId(event);
return switch (event) {
  case ParticipantMarkedAvailable e -> effects().asyncDone(
      componentClient.forEventSourcedEntity(id)
          .method(ParticipantSlotEntity::markAvailable)
          .invoke(new Commands.MarkAvailable(e.slotId(), e.participantId(), e.participantType())));
  // ... same pattern for UnmarkedAvailable, ParticipantBooked, ParticipantCanceled
};
```
Log each operation using the provided `logger`.

---

### 7. `FlightEndpoint`

**`markAvailable`** (scaffolded, needs entity call):
```java
componentClient.forEventSourcedEntity(slotId)
    .method(BookingSlotEntity::markSlotAvailable)
    .invoke(new Command.MarkSlotAvailable(new Participant(request.participantId(), participantType)));
return HttpResponses.ok();
```

**`unmarkAvailable`**: same pattern with `unmarkSlotAvailable`

**`getSlot`**:
```java
return componentClient.forEventSourcedEntity(slotId)
    .method(BookingSlotEntity::getSlot)
    .invoke();
```

**`slotsByStatus`**:
```java
return componentClient.forView()
    .method(ParticipantSlotsView::getSlotsByParticipantAndStatus)
    .invoke(new ParticipantStatusInput(participantId, status));
```

**`createBooking`** (booking flow):
```java
// 1. Validate future slot
if (!isFutureSlot(slotId)) throw HttpException.badRequest("slot is in the past");

// 2. Check flight conditions
var report = componentClient.forAgent()
    .inSession(UUID.randomUUID().toString())
    .method(FlightConditionsAgent::query)
    .invoke(slotId);
if (Boolean.FALSE.equals(report.meetsRequirements()))
    throw HttpException.badRequest("flight conditions do not meet requirements");

// 3. Book the slot
componentClient.forEventSourcedEntity(slotId)
    .method(BookingSlotEntity::bookSlot)
    .invoke(new Command.BookReservation(
        request.studentId(), request.aircraftId(), request.instructorId(), request.bookingId()));
return HttpResponses.created();
```

**`cancelBooking`**:
```java
componentClient.forEventSourcedEntity(slotId)
    .method(BookingSlotEntity::cancelBooking)
    .invoke(bookingId);
return HttpResponses.ok();
```

**`isFutureSlot(String slotId)` helper**:
```java
private static boolean isFutureSlot(String slotId) {
    String[] p = slotId.split("-");
    var slot = LocalDateTime.of(
        Integer.parseInt(p[0]), Integer.parseInt(p[1]),
        Integer.parseInt(p[2]), Integer.parseInt(p[3]), 0);
    return slot.isAfter(LocalDateTime.now());
}
```

---

## Testing Plan

### Unit Tests

| Test class | Component | Key scenarios |
|------------|-----------|---------------|
| `BookingSlotEntityTest` | `BookingSlotEntity` | Mark available → state has participant; book → 3 events emitted; cancel → 3 canceled events; book missing participant → error; double-cancel → no-op |
| `ParticipantSlotEntityTest` | `ParticipantSlotEntity` | Mark available → state `"available"`; book → state `"booked"` with bookingId; cancel → state `"canceled"` |

### Integration Tests

| Test class | Scope | Key scenarios |
|------------|-------|---------------|
| `ParticipantSlotsViewIntegrationTest` | View + Entity | Publish events via `getEventSourcedEntityIncomingMessages`; await Awaitility; query by participant+status |
| `FlightEndpointIntegrationTest` | Full stack via `httpClient` | Full lifecycle: mark 3 available → book → query booked → cancel → slot empty; past slot rejected; missing participant rejected |

---

## Operational Prerequisites

Before running the service locally:
1. Install Ollama: `curl -fsSL https://ollama.com/install.sh | sh`
2. Pull model: `ollama pull llama3.1:8b`
3. Start Ollama: `ollama serve` (or it starts automatically after install)
4. Run service: `mvn compile exec:exec` (or via `/akka:build`)
