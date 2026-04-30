# HTTP API Contract: Flight Training Scheduler

**Base path**: `/flight`
**Auth**: None (public, Internet-accessible)
**Content-Type**: `application/json`

---

## POST /flight/availability/{slotId}

Mark a participant as available for a time slot.

**Path params**:
- `slotId` — Time slot identifier in `YYYY-MM-DD-HH` format

**Request body**:
```json
{
  "participantId": "alice",
  "participantType": "student"
}
```
`participantType` values (case-insensitive): `student`, `instructor`, `aircraft`

**Success response**: `200 OK` (empty body)

**Error responses**:
- `400 Bad Request` — invalid `participantType`

---

## DELETE /flight/availability/{slotId}

Remove a participant's availability from a time slot.

**Path params**:
- `slotId` — Time slot identifier in `YYYY-MM-DD-HH` format

**Request body**:
```json
{
  "participantId": "alice",
  "participantType": "student"
}
```

**Success response**: `200 OK` (empty body)

**Error responses**:
- `400 Bad Request` — invalid `participantType`

---

## GET /flight/availability/{slotId}

Retrieve the current availability and booking state of a time slot.

**Path params**:
- `slotId` — Time slot identifier in `YYYY-MM-DD-HH` format

**Success response**: `200 OK`
```json
{
  "bookings": [
    {
      "participant": { "id": "alice", "participantType": "STUDENT" },
      "bookingId": "booking4"
    }
  ],
  "available": [
    { "id": "superteacher", "participantType": "INSTRUCTOR" },
    { "id": "superplane", "participantType": "AIRCRAFT" }
  ]
}
```

---

## POST /flight/bookings/{slotId}

Book a time slot. Requires all three specified participants to have marked availability. Flight conditions are verified before confirming.

**Path params**:
- `slotId` — Time slot identifier in `YYYY-MM-DD-HH` format

**Request body**:
```json
{
  "studentId": "alice",
  "aircraftId": "superplane",
  "instructorId": "superteacher",
  "bookingId": "booking4"
}
```

**Success response**: `201 Created` (empty body)

**Error responses**:
- `400 Bad Request` — slot is in the past
- `400 Bad Request` — one or more participants not available for the slot
- `400 Bad Request` — flight conditions do not meet requirements
- `500 Internal Server Error` — flight conditions service unavailable

---

## DELETE /flight/bookings/{slotId}/{bookingId}

Cancel an existing booking. Removes all three participant records for the booking.

**Path params**:
- `slotId` — Time slot identifier in `YYYY-MM-DD-HH` format
- `bookingId` — The booking identifier provided at booking creation

**Success response**: `200 OK` (empty body)

**Error responses**:
- `404 Not Found` — booking not found for the given slot and booking ID

---

## GET /flight/slots/{participantId}/{status}

Retrieve all time slots for a given participant filtered by status.

**Path params**:
- `participantId` — The participant's identifier
- `status` — One of: `available`, `booked`

**Success response**: `200 OK`
```json
{
  "slots": [
    {
      "slotId": "2025-12-10-10",
      "participantId": "alice",
      "participantType": "STUDENT",
      "bookingId": "booking4",
      "status": "booked"
    }
  ]
}
```
When `status = "available"`, `bookingId` will be an empty string.
Empty `slots` array (not an error) when no matching slots found.
