package io.example.application;

import akka.Done;
import akka.javasdk.annotations.Component;
import akka.javasdk.annotations.TypeName;
import akka.javasdk.eventsourcedentity.EventSourcedEntity;
import io.example.domain.Participant.ParticipantType;

@Component(id = "participant-slot")
public class ParticipantSlotEntity
        extends EventSourcedEntity<ParticipantSlotEntity.State, ParticipantSlotEntity.Event> {

    @Override
    public State emptyState() {
        return null;
    }

    public Effect<Done> markAvailable(Commands.MarkAvailable mark) {
        return effects()
                .persist(new Event.MarkedAvailable(mark.slotId(), mark.participantId(), mark.participantType()))
                .thenReply(__ -> Done.done());
    }

    public Effect<Done> unmarkAvailable(Commands.UnmarkAvailable unmark) {
        return effects()
                .persist(new Event.UnmarkedAvailable(unmark.slotId(), unmark.participantId(), unmark.participantType()))
                .thenReply(__ -> Done.done());
    }

    public Effect<Done> book(Commands.Book book) {
        return effects()
                .persist(new Event.Booked(book.slotId(), book.participantId(), book.participantType(), book.bookingId()))
                .thenReply(__ -> Done.done());
    }

    public Effect<Done> cancel(Commands.Cancel cancel) {
        return effects()
                .persist(new Event.Canceled(cancel.slotId(), cancel.participantId(), cancel.participantType(), cancel.bookingId()))
                .thenReply(__ -> Done.done());
    }

    @Override
    public State applyEvent(Event event) {
        return switch (event) {
            case Event.MarkedAvailable e ->
                new State(e.slotId(), e.participantId(), e.participantType(), "available", "");
            case Event.UnmarkedAvailable e ->
                new State(e.slotId(), e.participantId(), e.participantType(), "removed", "");
            case Event.Booked e ->
                new State(e.slotId(), e.participantId(), e.participantType(), "booked", e.bookingId());
            case Event.Canceled e ->
                new State(e.slotId(), e.participantId(), e.participantType(), "canceled", e.bookingId());
        };
    }

    public record State(
            String slotId,
            String participantId,
            ParticipantType participantType,
            String status,
            String bookingId) {
    }

    public sealed interface Commands {
        record MarkAvailable(String slotId, String participantId, ParticipantType participantType)
                implements Commands {}

        record UnmarkAvailable(String slotId, String participantId, ParticipantType participantType)
                implements Commands {}

        record Book(String slotId, String participantId, ParticipantType participantType, String bookingId)
                implements Commands {}

        record Cancel(String slotId, String participantId, ParticipantType participantType, String bookingId)
                implements Commands {}
    }

    public sealed interface Event {
        @TypeName("marked-available")
        record MarkedAvailable(String slotId, String participantId, ParticipantType participantType)
                implements Event {}

        @TypeName("unmarked-available")
        record UnmarkedAvailable(String slotId, String participantId, ParticipantType participantType)
                implements Event {}

        @TypeName("participant-booked")
        record Booked(String slotId, String participantId, ParticipantType participantType, String bookingId)
                implements Event {}

        @TypeName("participant-canceled")
        record Canceled(String slotId, String participantId, ParticipantType participantType, String bookingId)
                implements Event {}
    }
}
