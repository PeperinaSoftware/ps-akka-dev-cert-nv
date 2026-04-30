package io.example.application;

import static org.assertj.core.api.Assertions.assertThat;

import akka.javasdk.testkit.EventSourcedTestKit;
import io.example.application.BookingSlotEntity.Command;
import io.example.domain.BookingEvent;
import io.example.domain.Participant;
import io.example.domain.Participant.ParticipantType;
import io.example.domain.Timeslot;
import org.junit.jupiter.api.Test;

public class BookingSlotEntityTest {

  private static final String SLOT_ID = "2025-12-10-10";
  private static final String STUDENT_ID = "alice";
  private static final String AIRCRAFT_ID = "superplane";
  private static final String INSTRUCTOR_ID = "superteacher";
  private static final String BOOKING_ID = "booking1";

  private EventSourcedTestKit<Timeslot, BookingEvent, BookingSlotEntity> newKit() {
    return EventSourcedTestKit.of(SLOT_ID, BookingSlotEntity::new);
  }

  @Test
  void markSlotAvailable_addsParticipantToState() {
    var kit = newKit();
    var result =
        kit.method(BookingSlotEntity::markSlotAvailable)
            .invoke(new Command.MarkSlotAvailable(new Participant(STUDENT_ID, ParticipantType.STUDENT)));

    assertThat(result.isReply()).isTrue();
    assertThat(kit.getState().available())
        .anyMatch(p -> p.id().equals(STUDENT_ID) && p.participantType() == ParticipantType.STUDENT);
  }

  @Test
  void unmarkSlotAvailable_removesParticipantFromState() {
    var kit = newKit();
    kit.method(BookingSlotEntity::markSlotAvailable)
        .invoke(new Command.MarkSlotAvailable(new Participant(STUDENT_ID, ParticipantType.STUDENT)));

    kit.method(BookingSlotEntity::unmarkSlotAvailable)
        .invoke(
            new Command.UnmarkSlotAvailable(new Participant(STUDENT_ID, ParticipantType.STUDENT)));

    assertThat(kit.getState().available()).isEmpty();
  }

  @Test
  void bookSlot_emitsThreeParticipantBookedEvents() {
    var kit = newKit();
    markAllAvailable(kit);

    var result =
        kit.method(BookingSlotEntity::bookSlot)
            .invoke(
                new Command.BookReservation(
                    STUDENT_ID, AIRCRAFT_ID, INSTRUCTOR_ID, BOOKING_ID));

    assertThat(result.isReply()).isTrue();
    var events = result.getAllEvents();
    assertThat(events).hasSize(3);
    assertThat(events)
        .allMatch(e -> e instanceof BookingEvent.ParticipantBooked pb
            && pb.bookingId().equals(BOOKING_ID));
    assertThat(events)
        .anyMatch(e -> e instanceof BookingEvent.ParticipantBooked pb
            && pb.participantType() == ParticipantType.STUDENT);
    assertThat(events)
        .anyMatch(e -> e instanceof BookingEvent.ParticipantBooked pb
            && pb.participantType() == ParticipantType.AIRCRAFT);
    assertThat(events)
        .anyMatch(e -> e instanceof BookingEvent.ParticipantBooked pb
            && pb.participantType() == ParticipantType.INSTRUCTOR);
  }

  @Test
  void bookSlot_rejectsWhenParticipantMissing() {
    var kit = newKit();
    // Only mark student and aircraft — no instructor
    kit.method(BookingSlotEntity::markSlotAvailable)
        .invoke(new Command.MarkSlotAvailable(new Participant(STUDENT_ID, ParticipantType.STUDENT)));
    kit.method(BookingSlotEntity::markSlotAvailable)
        .invoke(
            new Command.MarkSlotAvailable(new Participant(AIRCRAFT_ID, ParticipantType.AIRCRAFT)));

    var result =
        kit.method(BookingSlotEntity::bookSlot)
            .invoke(
                new Command.BookReservation(
                    STUDENT_ID, AIRCRAFT_ID, INSTRUCTOR_ID, BOOKING_ID));

    assertThat(result.isError()).isTrue();
  }

  @Test
  void cancelBooking_emitsThreeCanceledEvents() {
    var kit = newKit();
    markAllAvailable(kit);
    kit.method(BookingSlotEntity::bookSlot)
        .invoke(new Command.BookReservation(STUDENT_ID, AIRCRAFT_ID, INSTRUCTOR_ID, BOOKING_ID));

    var result =
        kit.method(BookingSlotEntity::cancelBooking).invoke(BOOKING_ID);

    assertThat(result.isReply()).isTrue();
    var events = result.getAllEvents();
    assertThat(events).hasSize(3);
    assertThat(events)
        .allMatch(e -> e instanceof BookingEvent.ParticipantCanceled pc
            && pc.bookingId().equals(BOOKING_ID));
  }

  @Test
  void cancelBooking_rejectsNonExistentBooking() {
    var kit = newKit();

    var result = kit.method(BookingSlotEntity::cancelBooking).invoke("no-such-booking");

    assertThat(result.isError()).isTrue();
  }

  @Test
  void getSlot_returnsCurrentState() {
    var kit = newKit();
    kit.method(BookingSlotEntity::markSlotAvailable)
        .invoke(new Command.MarkSlotAvailable(new Participant(STUDENT_ID, ParticipantType.STUDENT)));

    var result = kit.method(BookingSlotEntity::getSlot).invoke();

    assertThat(result.isReply()).isTrue();
    assertThat(result.getReply().available())
        .anyMatch(p -> p.id().equals(STUDENT_ID));
  }

  private void markAllAvailable(EventSourcedTestKit<Timeslot, BookingEvent, BookingSlotEntity> kit) {
    kit.method(BookingSlotEntity::markSlotAvailable)
        .invoke(new Command.MarkSlotAvailable(new Participant(STUDENT_ID, ParticipantType.STUDENT)));
    kit.method(BookingSlotEntity::markSlotAvailable)
        .invoke(
            new Command.MarkSlotAvailable(new Participant(AIRCRAFT_ID, ParticipantType.AIRCRAFT)));
    kit.method(BookingSlotEntity::markSlotAvailable)
        .invoke(
            new Command.MarkSlotAvailable(
                new Participant(INSTRUCTOR_ID, ParticipantType.INSTRUCTOR)));
  }
}
