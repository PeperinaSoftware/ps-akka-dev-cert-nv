# Data Model: Flight Training Scheduler

**Branch**: `001-flight-training-scheduler` | **Date**: 2026-04-30

---

## Domain Objects (provided — do not modify)

### `Timeslot` (record)
State type for `BookingSlotEntity`.

| Field | Type | Description |
|-------|------|-------------|
| `bookings` | `Set<Timeslot.Booking>` | Active bookings in this slot |
| `available` | `Set<Participant>` | Participants who marked availability |

**Nested record `Timeslot.Booking`**:

| Field | Type | Description |
|-------|------|-------------|
| `participant` | `Participant` | The booked participant |
| `bookingId` | `String` | Client-provided booking identifier |

**Key methods (do not reimplement)**:
- `reserve(ParticipantMarkedAvailable)` → adds to `available`
- `unreserve(ParticipantUnmarkedAvailable)` → removes from `available`
- `book(ParticipantBooked)` → moves participant from `available` to `bookings`
- `cancelBooking(String bookingId)` → removes all bookings matching `bookingId`
- `isWaiting(id, type)` → checks if participant is in `available`
- `isBookable(studentId, aircraftId, instructorId)` → checks all three are waiting
- `findBooking(bookingId)` → returns list of matching booking entries

---

### `Participant` (record)
Shared domain value object.

| Field | Type | Description |
|-------|------|-------------|
| `id` | `String` | Unique participant identifier |
| `participantType` | `ParticipantType` | `STUDENT`, `INSTRUCTOR`, or `AIRCRAFT` |

---

### `BookingEvent` (sealed interface)
Events emitted by `BookingSlotEntity`. All have `@TypeName`.

| Event | TypeName | Fields |
|-------|----------|--------|
| `ParticipantMarkedAvailable` | `slot-reserved` | `slotId`, `participantId`, `participantType` |
| `ParticipantUnmarkedAvailable` | `slot-unreserved` | `slotId`, `participantId`, `participantType` |
| `ParticipantBooked` | `reservation-booked` | `slotId`, `participantId`, `participantType`, `bookingId` |
| `ParticipantCanceled` | `booking-participant-canceled` | `slotId`, `participantId`, `participantType`, `bookingId` |

---

## Application Components

### `BookingSlotEntity` (Event Sourced Entity)

**Entity ID**: `slotId` (format `YYYY-MM-DD-HH`)
**State type**: `Timeslot`
**Event type**: `BookingEvent`

#### Commands (inner sealed interface)

| Command | Fields | Description |
|---------|--------|-------------|
| `MarkSlotAvailable` | `Participant participant` | Add participant to available list |
| `UnmarkSlotAvailable` | `Participant participant` | Remove participant from available list |
| `BookReservation` | `studentId`, `aircraftId`, `instructorId`, `bookingId` | Create booking for 3 participants |
| *(parameterless style)* | `String bookingId` | Cancel booking by ID |

#### Command → Event mapping

| Command handler | Events emitted | Validation |
|----------------|----------------|------------|
| `markSlotAvailable` | 1× `ParticipantMarkedAvailable` | None (idempotent) |
| `unmarkSlotAvailable` | 1× `ParticipantUnmarkedAvailable` | None (idempotent) |
| `bookSlot` | 3× `ParticipantBooked` (student, aircraft, instructor) | `isBookable()` must be true |
| `cancelBooking(String)` | 3× `ParticipantCanceled` | `findBooking()` must be non-empty |

#### Event → State mapping (`applyEvent`)

| Event | State update |
|-------|-------------|
| `ParticipantMarkedAvailable` | `currentState().reserve(event)` |
| `ParticipantUnmarkedAvailable` | `currentState().unreserve(event)` |
| `ParticipantBooked` | `currentState().book(event)` |
| `ParticipantCanceled` | `currentState().cancelBooking(event.bookingId())` — called once per event but idempotent after first |

**Note**: `cancelBooking` in `Timeslot` filters by `bookingId`; calling it three times with the same ID after the first call is a no-op.

#### Read handler

| Method | Return | Description |
|--------|--------|-------------|
| `getSlot()` | `ReadOnlyEffect<Timeslot>` | Returns current `Timeslot` state |

---

### `ParticipantSlotEntity` (Event Sourced Entity)

**Entity ID**: `{slotId}-{participantId}` (derived by `SlotToParticipantConsumer`)
**State type**: `ParticipantSlotEntity.State`
**Event type**: `ParticipantSlotEntity.Event`

#### State

| Field | Type | Description |
|-------|------|-------------|
| `slotId` | `String` | The time slot identifier |
| `participantId` | `String` | The participant identifier |
| `participantType` | `ParticipantType` | `STUDENT`, `INSTRUCTOR`, `AIRCRAFT` |
| `status` | `String` | `"available"` or `"booked"` |
| `bookingId` | `String` | Non-null only when status is `"booked"`; `""` otherwise |

**`emptyState()`**: returns `null` (allowed for ESE `emptyState()`)

#### Commands → Events

| Command | Event emitted | New status |
|---------|--------------|-----------|
| `MarkAvailable` | `MarkedAvailable` | `"available"` |
| `UnmarkAvailable` | `UnmarkedAvailable` | (row deleted from view) |
| `Book` | `Booked` | `"booked"` |
| `Cancel` | `Canceled` | (row deleted from view) |

#### Event → State (`applyEvent`)

| Event | Result |
|-------|--------|
| `MarkedAvailable` | `new State(slotId, participantId, participantType, "available", "")` |
| `UnmarkedAvailable` | `new State(slotId, participantId, participantType, "removed", "")` |
| `Booked` | `new State(slotId, participantId, participantType, "booked", bookingId)` |
| `Canceled` | `new State(slotId, participantId, participantType, "canceled", bookingId)` |

---

### `ParticipantSlotsView` (View)

**Consumes**: `ParticipantSlotEntity` events
**Table**: `slot_rows`

#### Row type: `SlotRow`

| Field | Type | View column |
|-------|------|-------------|
| `slotId` | `String` | `slot_id` |
| `participantId` | `String` | `participant_id` |
| `participantType` | `String` | `participant_type` |
| `bookingId` | `String` | `booking_id` (empty string when not booked) |
| `status` | `String` | `status` |

#### View updater event handling

| Event | Action |
|-------|--------|
| `MarkedAvailable` | `effects().updateRow(new SlotRow(slotId, participantId, type, "", "available"))` |
| `UnmarkedAvailable` | `effects().deleteRow()` |
| `Booked` | `effects().updateRow(new SlotRow(slotId, participantId, type, bookingId, "booked"))` |
| `Canceled` | `effects().deleteRow()` |

#### Query methods

| Method | Query | Input |
|--------|-------|-------|
| `getSlotsByParticipantAndStatus(ParticipantStatusInput)` | `SELECT * AS slots FROM slot_rows WHERE participant_id = :input.participantId AND status = :input.status` | `participantId`, `status` |
| `getSlotsByParticipant(String)` | `SELECT * AS slots FROM slot_rows WHERE participant_id = :participantId` | `participantId` |

---

### `SlotToParticipantConsumer` (Consumer)

**Consumes**: `BookingSlotEntity` events

#### Event → Command routing

| Consumed event | Target entity ID | Command dispatched |
|---------------|------------------|--------------------|
| `ParticipantMarkedAvailable` | `{slotId}-{participantId}` | `ParticipantSlotEntity.Commands.MarkAvailable` |
| `ParticipantUnmarkedAvailable` | `{slotId}-{participantId}` | `ParticipantSlotEntity.Commands.UnmarkAvailable` |
| `ParticipantBooked` | `{slotId}-{participantId}` | `ParticipantSlotEntity.Commands.Book` |
| `ParticipantCanceled` | `{slotId}-{participantId}` | `ParticipantSlotEntity.Commands.Cancel` |

---

### `FlightConditionsAgent` (Agent)

**LLM**: Ollama `llama3.1:8b` (via `application.conf`)
**Session**: Fresh UUID per invocation (stateless)

#### Response type: `ConditionsReport`

| Field | Type | Semantics |
|-------|------|-----------|
| `timeSlotId` | `String` | Echo of the queried slot ID |
| `meetsRequirements` | `Boolean` (nullable) | `true` = approve; `false` = reject; `null` = conditional approve (too far in future) |

#### System message directives
- Evaluate temperature, precipitation, turbulence, and wind holistically
- If the slot date is more than 10 days from today, return `null` for `meetsRequirements`
- Return results as JSON matching `{"timeSlotId": "...", "meetsRequirements": true|false|null}`
- Use `getWeatherForecast` tool to retrieve forecast data before evaluating

#### `getWeatherForecast` tool
- Input: `timeSlotId` (String)
- Returns: simulated or heuristic weather data string for the given date-hour
- Implementation: can use deterministic heuristics (e.g., based on month/hour patterns) to produce both acceptable and poor weather scenarios for testing

---

### `FlightEndpoint` (HTTP Endpoint)

**Path prefix**: `/flight`
**ACL**: `@Acl(allow = @Acl.Matcher(principal = Acl.Principal.INTERNET))`

#### Request types

| Record | Fields |
|--------|--------|
| `BookingRequest` | `studentId`, `aircraftId`, `instructorId`, `bookingId` |
| `AvailabilityRequest` | `participantId`, `participantType` |

#### Route → Component mapping

| Route | Component | Notes |
|-------|-----------|-------|
| `POST /flight/availability/{slotId}` | `BookingSlotEntity.markSlotAvailable` | Parse + validate `participantType` (already scaffolded) |
| `DELETE /flight/availability/{slotId}` | `BookingSlotEntity.unmarkSlotAvailable` | Parse + validate `participantType` |
| `GET /flight/availability/{slotId}` | `BookingSlotEntity.getSlot` | Returns `Timeslot` directly |
| `POST /flight/bookings/{slotId}` | `FlightConditionsAgent` → `BookingSlotEntity.bookSlot` | Validate future slot → agent → entity |
| `DELETE /flight/bookings/{slotId}/{bookingId}` | `BookingSlotEntity.cancelBooking` | Pass `bookingId` |
| `GET /flight/slots/{participantId}/{status}` | `ParticipantSlotsView.getSlotsByParticipantAndStatus` | Pass `ParticipantStatusInput` |

#### Booking flow (createBooking)
1. Parse `slotId` → `LocalDateTime`; reject with HTTP 400 if past
2. Call `FlightConditionsAgent.query(slotId)` in new session
3. If `meetsRequirements == false` → return HTTP 400 with conditions message
4. Call `BookingSlotEntity.bookSlot(BookReservation)` → return HTTP 201
