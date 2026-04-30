# Feature Specification: Flight Training Scheduler

**Feature Branch**: `001-flight-training-scheduler`
**Created**: 2026-04-30
**Status**: Draft
**Input**: User description: "Flight Training Scheduler — full backend implementation for the Akka developer certification"

## Clarifications

### Session 2026-04-30

- Q: What specific meteorological/operational conditions does the FlightConditions agent evaluate? → A: Broader multi-factor criteria — temperature, precipitation, turbulence, and wind — evaluated holistically by the agent using aviation safety judgment (no single fixed numeric threshold).
- Q: Can a single time slot hold multiple simultaneous bookings using different participant combinations? → A: Yes — a slot can have multiple bookings; each requires exactly one student, one instructor, and one aircraft; participants can hold multiple reservations across slots.
- Q: Which LLM provider and model should the FlightConditions agent use? → A: Ollama running locally with model `llama3.1:8b` — no external API key required.

## User Scenarios & Testing *(mandatory)*

### User Story 1 — Participant Marks Availability for a Time Slot (Priority: P1)

A participant (student, instructor, or aircraft) signals that they are free for a given time slot so they can be considered for a flight training booking.

**Why this priority**: Availability is the prerequisite for all other operations. Without it, no booking can ever be created.

**Independent Test**: A participant can POST availability for a slot, then GET the slot status and see themselves listed in the `available` array.

**Acceptance Scenarios**:

1. **Given** a valid future time slot ID (`YYYY-MM-DD-HH`), **When** a student POSTs their participant ID and type to `/flight/availability/{slotId}`, **Then** the slot registers the student as available and returns success.
2. **Given** three participants (student, instructor, aircraft) have each POSTed availability for the same slot, **When** a GET is made to `/flight/availability/{slotId}`, **Then** all three appear in the `available` list.
3. **Given** a participant has marked availability, **When** they DELETE their availability for that slot, **Then** the participant is removed from the slot's available list.
4. **Given** an invalid slot ID format (e.g. `2025-13-99-25`), **When** a participant posts availability, **Then** the system rejects the request with a descriptive error.

---

### User Story 2 — Student Books a Flight Training Session (Priority: P1)

A student selects a time slot where they, an instructor, and an aircraft are all available, confirms flight conditions are acceptable, and creates a confirmed booking.

**Why this priority**: Booking is the core value of the system — all other features exist to support it.

**Independent Test**: Given three participants with availability on the same future slot, a student POSTs a booking request and receives a booking ID that can be used for future cancellation.

**Acceptance Scenarios**:

1. **Given** a student, an instructor, and an aircraft are all available for slot `2025-12-10-10`, **When** the student POSTs a booking with all three IDs to `/flight/bookings/2025-12-10-10`, **Then** the booking is created and returns the booking ID.
2. **Given** a valid booking request, **When** the flight conditions service approves conditions for the slot's time, **Then** the booking is confirmed.
3. **Given** a booking request where the aircraft or instructor is NOT in the slot's available list, **When** the student POSTs the booking, **Then** the system rejects it with a descriptive error.
4. **Given** a past time slot (e.g. `2020-01-01-09`), **When** a student attempts to book it, **Then** the system rejects the booking with an error indicating only future slots can be booked.
5. **Given** the flight conditions service determines conditions do not meet minimum requirements and the slot is not too far in the future to predict, **When** the student attempts to book, **Then** the booking is rejected with a conditions-related message.

---

### User Story 3 — Participant Views Their Scheduled Slots by Status (Priority: P2)

A participant queries the system to see all their time slots filtered by status (`available` or `booked`), so they can manage their schedule.

**Why this priority**: Participants need visibility into their own schedule to make informed decisions and to retrieve booking IDs for cancellation.

**Independent Test**: After marking availability and completing a booking, a student can call `/flight/slots/{participantId}/available` and `/flight/slots/{participantId}/booked` and receive the correct entries in each response.

**Acceptance Scenarios**:

1. **Given** a student has marked availability for two slots and booked one of them, **When** they query `/flight/slots/{studentId}/available`, **Then** only the still-available (not yet booked) slot appears.
2. **Given** a student has an active booking, **When** they query `/flight/slots/{studentId}/booked`, **Then** the response includes the slot ID, booking ID, participant type, and status.
3. **Given** a participant ID with no registered activity, **When** querying their slots, **Then** an empty list is returned (not an error).
4. **Given** an aircraft participant, **When** querying `/flight/slots/{aircraftId}/available`, **Then** only slots where that aircraft has registered availability are returned.

---

### User Story 4 — Student Cancels an Existing Booking (Priority: P2)

A student cancels a previously confirmed booking, freeing all three participants from that slot.

**Why this priority**: Cancellations are a normal part of scheduling and must be handled cleanly to avoid locking participants into slots they can no longer attend.

**Independent Test**: Given an active booking with ID `booking4` on slot `2025-12-10-10`, a DELETE to `/flight/bookings/2025-12-10-10/booking4` removes the booking and all participant records for it.

**Acceptance Scenarios**:

1. **Given** an active booking exists on a slot, **When** a DELETE is made to `/flight/bookings/{slotId}/{bookingId}`, **Then** the booking is canceled and the slot has no remaining bookings.
2. **Given** a booking is canceled, **When** each of the three participants' slot statuses are queried, **Then** their `booked` list no longer includes that slot.
3. **Given** a non-existent booking ID, **When** a cancellation is attempted, **Then** the system returns an appropriate not-found error.

---

### Edge Cases

- What happens when the same participant marks availability twice for the same slot? (System handles it idempotently — no duplicate entries.)
- What happens when a slot ID does not conform to `YYYY-MM-DD-HH`? (System rejects with a clear format error.)
- What happens when a booking is attempted for a slot where only two of the three required participant types are available? (Rejected with a descriptive error.)
- What happens when the flight conditions service is unreachable or times out? (Booking fails with a service-unavailable error; it does not silently succeed.)
- What happens when two students simultaneously attempt to book the same slot using the same aircraft? (Exactly one booking succeeds; the other receives a conflict error — no double bookings.)
- What happens when a booking ID is provided that already exists on a different slot? (Each booking ID must be treated as globally unique; reuse is not permitted.)

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: System MUST allow any participant (student, instructor, or aircraft) to register availability for a given time slot.
- **FR-002**: System MUST allow any participant to remove their availability from a given time slot.
- **FR-003**: System MUST expose the current availability and booking state of a time slot on demand.
- **FR-004**: System MUST allow a student to book a time slot by specifying exactly one student ID, one instructor ID, and one aircraft ID.
- **FR-005**: System MUST reject a booking if any of the three specified participants has not marked availability for that slot.
- **FR-006**: System MUST reject any booking for a time slot whose date and hour is in the past at the time of the booking request.
- **FR-007**: System MUST consult a flight conditions service before confirming any booking; the booking proceeds only if conditions are approved or conditionally approved. The agent evaluates a broad set of meteorological factors — temperature, precipitation, turbulence, and wind — holistically against aviation safety standards; no single fixed numeric threshold governs approval.
- **FR-008**: When the flight conditions service cannot predict conditions (slot is too far in the future for reliable forecasts), the system MUST conditionally approve the booking and allow it to proceed.
- **FR-009**: A single slot MAY contain multiple active bookings using different participant combinations. Each booking MUST involve exactly one student, one instructor, and one aircraft. A participant MUST NOT appear in more than one active booking for the same slot (no double-booking of the same individual within a slot).
- **FR-010**: System MUST allow cancellation of an existing booking by providing the slot ID and booking ID.
- **FR-011**: Upon booking cancellation, all three participant records for that slot MUST be updated to reflect the cancellation.
- **FR-012**: System MUST allow querying all time slots for a given participant filtered by status (`available` or `booked`).
- **FR-013**: Time slot IDs MUST follow the format `YYYY-MM-DD-HH` (year-month-day-hour in 24-hour time).
- **FR-014**: The response for a participant's booked slots MUST include enough information to cancel that booking (both slot ID and booking ID).
- **FR-015**: Multiple participants of the same type MAY mark availability for the same slot (e.g., two instructors can both be available for the same slot).

### Key Entities

- **Timeslot**: A bookable time window identified by a `YYYY-MM-DD-HH` string. Maintains two lists: participants who have indicated availability, and confirmed bookings. A timeslot can hold multiple simultaneous bookings using different participant combinations. Each booking references exactly one student, one instructor, and one aircraft; no participant may appear in more than one booking for the same slot.
- **Participant**: Any schedulable entity — a `student`, `instructor`, or `aircraft` — identified by a unique string ID.
- **Booking**: A confirmed reservation within a timeslot. Contains a client-provided booking ID and references to the three participant IDs (student, instructor, aircraft). Can be canceled but not modified.
- **ParticipantSlotRecord**: A per-participant view of a single slot, keyed by the combination of slot ID and participant ID. Tracks the slot status (`available` or `booked`) and the associated booking ID. Supports participant-centric schedule queries.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Participants can mark or remove availability within 1 second under normal operating conditions.
- **SC-002**: A booking request — including flight conditions verification — completes in under 30 seconds.
- **SC-003**: Participant slot queries return accurate, up-to-date results within 5 seconds of the most recent state change.
- **SC-004**: The system rejects 100% of invalid booking attempts (past slot, missing participant, failed conditions) with a descriptive error message.
- **SC-005**: Concurrent booking attempts on the same slot result in exactly one accepted booking; all others are rejected — zero double bookings.
- **SC-006**: A booking cancellation is fully reflected across all three participant records within 10 seconds.
- **SC-007**: All six HTTP API routes function correctly as verified by an automated test script covering the full lifecycle: availability registration, booking, status querying, and cancellation.

## Assumptions

- The slot ID format (`YYYY-MM-DD-HH`) is validated at the API boundary; the backend treats slot IDs as opaque string keys after validation.
- "Future" is determined at booking time using the server's local clock; no timezone handling is required.
- A participant may hold multiple availability entries and multiple bookings simultaneously (no single-booking constraint per participant across different slots).
- Booking IDs are provided by the client in the booking request body (not auto-generated by the server), consistent with the README examples.
- The flight conditions service's "conditional approval" for far-future slots means the booking proceeds, but conditions at flight time are not guaranteed.
- The FlightConditions agent uses Ollama running locally with model `llama3.1:8b`; no external cloud API key is required. The service must have Ollama running and the model pulled before startup.
- No authentication or authorization is required; all endpoints are publicly accessible (within the scope of the certification).
- No participant qualification matching is required (any instructor can teach any student in any aircraft).
- The domain objects (business logic records) are already provided in the template repository and must not be modified; only the Akka SDK components need to be implemented.
