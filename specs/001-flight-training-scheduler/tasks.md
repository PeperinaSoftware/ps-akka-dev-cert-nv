# Tasks: Flight Training Scheduler

**Input**: Design documents from `/specs/001-flight-training-scheduler/`
**Prerequisites**: plan.md ✓, spec.md ✓, research.md ✓, data-model.md ✓, contracts/ ✓

**Organization**: Tasks are grouped by user story. Each phase delivers an independently testable increment.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no shared dependencies)
- **[Story]**: Maps to user story from spec.md (US1–US4)
- All file paths are relative to the repository root

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Configuration required before any component can be run or tested.

- [X] T001 Create `src/main/resources/application.conf` with Ollama agent model config (`model-provider = ollama`, `model-name = "llama3.1:8b"`, `base-url = "http://localhost:11434"`, `response-timeout = 2m`)

**Checkpoint**: `mvn compile` succeeds; Ollama is running with `ollama pull llama3.1:8b`

---

## Phase 2: Foundational — BookingSlotEntity (Blocking Prerequisite)

**Purpose**: The `BookingSlotEntity` is the system of record for all slot state. Every other component consumes its events. No user story can be tested until this entity is complete.

**⚠️ CRITICAL**: US1, US2, US3, and US4 all depend on this phase.

- [X] T002 Implement `applyEvent(BookingEvent)` in `src/main/java/io/example/application/BookingSlotEntity.java` routing each event to the correct `Timeslot` method: `reserve`, `unreserve`, `book`, `cancelBooking`
- [X] T003 Implement `getSlot()` read handler in `src/main/java/io/example/application/BookingSlotEntity.java` returning `effects().reply(currentState())`
- [X] T004 Implement `markSlotAvailable` and `unmarkSlotAvailable` command handlers in `src/main/java/io/example/application/BookingSlotEntity.java` persisting `ParticipantMarkedAvailable` / `ParticipantUnmarkedAvailable` events and replying `Done`
- [X] T005 Implement `bookSlot(BookReservation)` in `src/main/java/io/example/application/BookingSlotEntity.java`: validate `currentState().isBookable(...)`, persist list of 3 `ParticipantBooked` events (student, aircraft, instructor), reply `Done`; return error if not bookable
- [X] T006 Implement `cancelBooking(String bookingId)` in `src/main/java/io/example/application/BookingSlotEntity.java`: call `findBooking(bookingId)`, persist list of 3 `ParticipantCanceled` events from the result, reply `Done`; return error if booking not found
- [X] T007 Write `BookingSlotEntityTest` (using `EventSourcedTestKit`) in `src/test/java/io/example/application/BookingSlotEntityTest.java` covering: mark available → participant in state; book valid slot → 3 events emitted; book invalid (missing participant) → error; cancel existing → 3 cancel events; cancel non-existent → error

**Checkpoint**: `mvn test -Dtest=BookingSlotEntityTest` passes

---

## Phase 3: User Story 1 — Participant Marks Availability (Priority: P1) 🎯 MVP Start

**Goal**: Participants can register and remove availability for a slot, and the slot state can be queried via HTTP.

**Independent Test**: POST availability for 3 participants → GET `/flight/availability/{slotId}` → all 3 appear in `available` list; DELETE one → it is removed.

- [X] T008 [US1] Implement `FlightEndpoint.markAvailable` entity call in `src/main/java/io/example/api/FlightEndpoint.java`: invoke `BookingSlotEntity::markSlotAvailable` with `new Participant(request.participantId(), participantType)` via `componentClient.forEventSourcedEntity(slotId)`, return `HttpResponses.ok()`
- [X] T009 [US1] Implement `FlightEndpoint.unmarkAvailable` entity call in `src/main/java/io/example/api/FlightEndpoint.java`: invoke `BookingSlotEntity::unmarkSlotAvailable` via `componentClient.forEventSourcedEntity(slotId)`, return `HttpResponses.ok()`
- [ ] T010 [US1] Implement `FlightEndpoint.getSlot` in `src/main/java/io/example/api/FlightEndpoint.java`: invoke `BookingSlotEntity::getSlot` via `componentClient.forEventSourcedEntity(slotId)` and return the resulting `Timeslot`

**Checkpoint**: Start service locally (`mvn compile exec:exec`); run curl commands from README for availability: mark 3 participants, GET slot, DELETE one, GET again → correct output

---

## Phase 4: User Story 2 — Student Books a Flight Training Session (Priority: P1)

**Goal**: A student can book a slot (requires all 3 participants available + flight conditions approval).

**Independent Test**: Mark 3 participants available → POST `/flight/bookings/{slotId}` → `201 Created`; attempt booking with missing participant → `400`; attempt past slot → `400`.

- [ ] T011 [US2] Implement `FlightConditionsAgent` in `src/main/java/io/example/application/FlightConditionsAgent.java`: write `SYSTEM_MESSAGE` instructing the model to evaluate temperature, precipitation, turbulence, and wind holistically using `getWeatherForecast` tool, return JSON `{"timeSlotId":"...","meetsRequirements":true|false|null}` (null when slot > 10 days in future); change `.responseAs(ConditionsReport.class)` call and update `.userMessage("Evaluate flight conditions for time slot: " + timeSlotId)`
- [ ] T012 [US2] Implement `getWeatherForecast(String timeSlotId)` `@FunctionTool` in `src/main/java/io/example/application/FlightConditionsAgent.java`: parse month and hour from `YYYY-MM-DD-HH`, return a descriptive weather string with temperature (°C), wind (km/h), precipitation (mm), and turbulence level; use deterministic heuristics so summer mornings return clear conditions and winter evenings return stormy conditions
- [ ] T013 [US2] Implement `FlightEndpoint.createBooking` in `src/main/java/io/example/api/FlightEndpoint.java`: add `isFutureSlot(String)` private helper (parse `YYYY-MM-DD-HH` via `LocalDateTime`, compare with `LocalDateTime.now()`); validate future slot (throw `HttpException.badRequest` if past); call `FlightConditionsAgent::query` via `componentClient.forAgent().inSession(UUID.randomUUID().toString())`; reject with `HttpException.badRequest` if `meetsRequirements == false`; invoke `BookingSlotEntity::bookSlot` with `BookReservation`; return `HttpResponses.created()`

**Checkpoint**: Full booking flow via curl (README example): mark 3 available → book → `201`; verify conditions rejection with a deliberately stormy slot

---

## Phase 5: User Story 3 — Participant Views Their Scheduled Slots (Priority: P2)

**Goal**: Any participant can query all their slots filtered by status (`available` or `booked`).

**Independent Test**: After marking availability and booking, `GET /flight/slots/alice/available` returns available slots; `GET /flight/slots/alice/booked` returns booked slots with slot ID and booking ID.

- [ ] T014 [P] [US3] Implement `ParticipantSlotEntity` in `src/main/java/io/example/application/ParticipantSlotEntity.java`: (a) `applyEvent` — return new `State` for each event type (MarkedAvailable→status `"available"`, UnmarkedAvailable→`"removed"`, Booked→`"booked"` with bookingId, Canceled→`"canceled"`); never return null; (b) all 4 command handlers (`markAvailable`, `unmarkAvailable`, `book`, `cancel`) — each persists the corresponding event and replies `Done.done()`
- [ ] T015 [P] [US3] Implement `ParticipantSlotsView.ParticipantSlotsViewUpdater.onEvent` and add `@Query` annotations in `src/main/java/io/example/application/ParticipantSlotsView.java`: switch on all 4 event types (MarkedAvailable→`updateRow` with status `"available"`, UnmarkedAvailable→`deleteRow`, Booked→`updateRow` with status `"booked"` and bookingId, Canceled→`deleteRow`); annotate `getSlotsByParticipantAndStatus` with `@Query("SELECT * AS slots FROM slot_rows WHERE participant_id = :input.participantId AND status = :input.status")` and `getSlotsByParticipant` with `@Query("SELECT * AS slots FROM slot_rows WHERE participant_id = :participantId")`
- [ ] T016 [US3] Implement `SlotToParticipantConsumer.onEvent(BookingEvent)` in `src/main/java/io/example/application/SlotToParticipantConsumer.java`: switch on all 4 `BookingEvent` types, use `participantSlotId(event)` as entity ID, invoke the corresponding `ParticipantSlotEntity` command (`MarkAvailable`, `UnmarkAvailable`, `Book`, `Cancel`) via `componentClient.forEventSourcedEntity(id).method(...).invoke(...)`, log each operation, return `effects().asyncDone(...)`
- [ ] T017 [US3] Implement `FlightEndpoint.slotsByStatus` in `src/main/java/io/example/api/FlightEndpoint.java`: invoke `ParticipantSlotsView::getSlotsByParticipantAndStatus` via `componentClient.forView()` with `new ParticipantStatusInput(participantId, status)` and return the resulting `SlotList`

**Checkpoint**: Run full README curl sequence: mark → book → `GET /flight/slots/alice/booked` → response includes slotId, bookingId, participantType, status

---

## Phase 6: User Story 4 — Student Cancels an Existing Booking (Priority: P2)

**Goal**: A booking can be canceled by slot ID + booking ID, removing all three participant records.

**Independent Test**: After completing a booking, `DELETE /flight/bookings/{slotId}/{bookingId}` → `200 OK`; `GET /flight/availability/{slotId}` → empty; `GET /flight/slots/alice/booked` → empty.

- [ ] T018 [US4] Implement `FlightEndpoint.cancelBooking` in `src/main/java/io/example/api/FlightEndpoint.java`: invoke `BookingSlotEntity::cancelBooking` via `componentClient.forEventSourcedEntity(slotId).method(BookingSlotEntity::cancelBooking).invoke(bookingId)`; return `HttpResponses.ok()`

**Checkpoint**: Run full README cancellation sequence: mark → book → cancel → verify slot empty → verify participant slots empty

---

## Phase 7: Polish & Integration Tests

**Purpose**: Validate end-to-end correctness with automated tests and confirm build health.

- [ ] T019 [P] Write `ParticipantSlotsViewIntegrationTest` in `src/test/java/io/example/application/ParticipantSlotsViewIntegrationTest.java` extending `TestKitSupport`: use `testKit.getEventSourcedEntityIncomingMessages(ParticipantSlotEntity.class)` to publish events; use `Awaitility.await()` to poll `componentClient.forView().method(ParticipantSlotsView::getSlotsByParticipantAndStatus).invoke(...)` until expected rows appear; cover `available` and `booked` status queries
- [ ] T020 [P] Write `FlightEndpointIntegrationTest` in `src/test/java/io/example/api/FlightEndpointIntegrationTest.java` extending `TestKitSupport`: use `httpClient` (not `componentClient`) for all calls; cover full lifecycle (mark 3 available → book → query booked → cancel → slot empty); cover error cases (past slot, missing participant)
- [ ] T021 Run `mvn verify` and resolve any compilation errors, test failures, or spotless formatting violations; fix issues in place without changing domain objects

**Checkpoint**: `mvn verify` passes; all tests green

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: No dependencies — start immediately
- **Foundational (Phase 2)**: Depends on Phase 1 — **blocks all user stories**
- **US1 (Phase 3)**: Depends on Phase 2 (BookingSlotEntity must be complete)
- **US2 (Phase 4)**: Depends on Phase 3 (availability must work to test booking)
- **US3 (Phase 5)**: Depends on Phase 2 (consumes BookingSlotEntity events); T014 and T015 can start as soon as Phase 2 is done
- **US4 (Phase 6)**: Depends on Phase 5 (consumer must propagate cancel events to ParticipantSlotEntity)
- **Polish (Phase 7)**: Depends on Phase 6 (all components complete)

### User Story Dependencies

- **US1 (P1)**: Unblocked after Phase 2
- **US2 (P1)**: Depends on US1 (booking requires available participants)
- **US3 (P2)**: Partially parallelizable with US1/US2 — T014 and T015 can start after Phase 2; T016/T017 need US2 complete to test end-to-end
- **US4 (P2)**: Depends on US3 (consumer + ParticipantSlotEntity must handle cancel events)

### Within Each Phase

- Implement → compile (`mvn compile`) → run service → validate with curl → proceed
- T014 and T015 (Phase 5) are marked [P] — different files, no shared state

---

## Parallel Opportunities

### Phase 2 (Foundational)
```
# T002–T006 must be sequential in the same file
# T007 (test) can overlap with reading/planning T008–T010
```

### Phase 5 (US3)
```
# T014 and T015 run in parallel (different files):
Task T014: Implement ParticipantSlotEntity in ...ParticipantSlotEntity.java
Task T015: Implement ParticipantSlotsView in ...ParticipantSlotsView.java
```

### Phase 7 (Polish)
```
# T019 and T020 run in parallel (different test files):
Task T019: Write ParticipantSlotsViewIntegrationTest
Task T020: Write FlightEndpointIntegrationTest
```

---

## Implementation Strategy

### MVP Scope (US1 only — Phases 1–3)

1. Complete Phase 1: Create `application.conf`
2. Complete Phase 2: Implement `BookingSlotEntity` + unit test
3. Complete Phase 3: Implement availability routes in `FlightEndpoint`
4. **VALIDATE**: `curl` mark/unmark/get availability — working end-to-end

### Incremental Delivery

1. Phase 1 + 2 → Entity foundation ready
2. + Phase 3 (US1) → Availability management working
3. + Phase 4 (US2) → Full booking flow with AI conditions check
4. + Phase 5 (US3) → Participant schedule queries working
5. + Phase 6 (US4) → Cancellation working
6. + Phase 7 → All tests green, build verified

---

## Notes

- Domain objects in `io/example/domain/` are **read-only** — do not modify `Timeslot.java`, `BookingEvent.java`, or `Participant.java`
- `BookingSlotEntity.emptyState()` is already implemented in the scaffold (returns `new Timeslot(HashSet.newHashSet(10), HashSet.newHashSet(10))`) — do not replace it
- `ParticipantSlotEntity.emptyState()` must return `null` (correct for ESE when first event creates state)
- `responseAs` (not `responseConformsTo`) is required for Ollama — Ollama does not support JSON-schema enforcement
- `SlotToParticipantConsumer.participantSlotId()` helper is already implemented in the scaffold — use it, do not rewrite it
- Spotless formatting runs automatically on `mvn compile` — let it reformat rather than fighting it
