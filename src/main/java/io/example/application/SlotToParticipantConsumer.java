package io.example.application;

import akka.javasdk.annotations.Component;
import akka.javasdk.annotations.Consume;
import akka.javasdk.client.ComponentClient;
import akka.javasdk.consumer.Consumer;
import io.example.domain.BookingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component(id = "booking-slot-consumer")
@Consume.FromEventSourcedEntity(BookingSlotEntity.class)
public class SlotToParticipantConsumer extends Consumer {

    private final ComponentClient client;
    private final Logger logger = LoggerFactory.getLogger(getClass());

    public SlotToParticipantConsumer(ComponentClient client) {
        this.client = client;
    }

    public Effect onEvent(BookingEvent event) {
        String id = participantSlotId(event);
        switch (event) {
            case BookingEvent.ParticipantMarkedAvailable e -> {
                logger.info("Marking slot {} available for participant {}", e.slotId(), e.participantId());
                client.forEventSourcedEntity(id)
                        .method(ParticipantSlotEntity::markAvailable)
                        .invoke(new ParticipantSlotEntity.Commands.MarkAvailable(
                                e.slotId(), e.participantId(), e.participantType()));
            }
            case BookingEvent.ParticipantUnmarkedAvailable e -> {
                logger.info("Unmarking slot {} available for participant {}", e.slotId(), e.participantId());
                client.forEventSourcedEntity(id)
                        .method(ParticipantSlotEntity::unmarkAvailable)
                        .invoke(new ParticipantSlotEntity.Commands.UnmarkAvailable(
                                e.slotId(), e.participantId(), e.participantType()));
            }
            case BookingEvent.ParticipantBooked e -> {
                logger.info("Booking slot {} for participant {}", e.slotId(), e.participantId());
                client.forEventSourcedEntity(id)
                        .method(ParticipantSlotEntity::book)
                        .invoke(new ParticipantSlotEntity.Commands.Book(
                                e.slotId(), e.participantId(), e.participantType(), e.bookingId()));
            }
            case BookingEvent.ParticipantCanceled e -> {
                logger.info("Canceling booking {} for participant {}", e.bookingId(), e.participantId());
                client.forEventSourcedEntity(id)
                        .method(ParticipantSlotEntity::cancel)
                        .invoke(new ParticipantSlotEntity.Commands.Cancel(
                                e.slotId(), e.participantId(), e.participantType(), e.bookingId()));
            }
        }
        return effects().done();
    }

    private String participantSlotId(BookingEvent event) {
        return switch (event) {
            case BookingEvent.ParticipantBooked evt -> evt.slotId() + "-" + evt.participantId();
            case BookingEvent.ParticipantUnmarkedAvailable evt -> evt.slotId() + "-" + evt.participantId();
            case BookingEvent.ParticipantMarkedAvailable evt -> evt.slotId() + "-" + evt.participantId();
            case BookingEvent.ParticipantCanceled evt -> evt.slotId() + "-" + evt.participantId();
        };
    }
}
