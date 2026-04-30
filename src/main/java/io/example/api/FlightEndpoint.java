package io.example.api;

import java.time.LocalDateTime;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import akka.http.javadsl.model.HttpResponse;
import akka.javasdk.annotations.Acl;
import akka.javasdk.annotations.http.Delete;
import akka.javasdk.annotations.http.Get;
import akka.javasdk.annotations.http.HttpEndpoint;
import akka.javasdk.annotations.http.Post;
import akka.javasdk.client.ComponentClient;
import akka.javasdk.http.AbstractHttpEndpoint;
import akka.javasdk.http.HttpException;
import akka.javasdk.http.HttpResponses;
import io.example.application.BookingSlotEntity;
import io.example.application.BookingSlotEntity.Command;
import io.example.application.FlightConditionsAgent;
import io.example.application.ParticipantSlotsView;
import io.example.application.ParticipantSlotsView.SlotList;
import io.example.domain.Participant;
import io.example.domain.Participant.ParticipantType;
import io.example.domain.Timeslot;

@Acl(allow = @Acl.Matcher(principal = Acl.Principal.INTERNET))
@HttpEndpoint("/flight")
public class FlightEndpoint extends AbstractHttpEndpoint {
    private final Logger log = LoggerFactory.getLogger(FlightEndpoint.class);

    private final ComponentClient componentClient;

    public FlightEndpoint(ComponentClient componentClient) {
        this.componentClient = componentClient;
    }

    @Post("/bookings/{slotId}")
    public HttpResponse createBooking(String slotId, BookingRequest request) {
        log.info("Creating booking for slot {}: {}", slotId, request);

        if (!isFutureSlot(slotId)) {
            throw HttpException.badRequest("slot is in the past");
        }

        var report = componentClient.forAgent()
                .inSession(UUID.randomUUID().toString())
                .method(FlightConditionsAgent::query)
                .invoke(slotId);

        if (Boolean.FALSE.equals(report.meetsRequirements())) {
            throw HttpException.badRequest("flight conditions do not meet requirements");
        }

        componentClient.forEventSourcedEntity(slotId)
                .method(BookingSlotEntity::bookSlot)
                .invoke(new Command.BookReservation(
                        request.studentId(), request.aircraftId(), request.instructorId(), request.bookingId()));

        return HttpResponses.created();
    }

    @Delete("/bookings/{slotId}/{bookingId}")
    public HttpResponse cancelBooking(String slotId, String bookingId) {
        log.info("Canceling booking id {}", bookingId);

        componentClient.forEventSourcedEntity(slotId)
                .method(BookingSlotEntity::cancelBooking)
                .invoke(bookingId);

        return HttpResponses.ok();
    }

    @Get("/slots/{participantId}/{status}")
    public SlotList slotsByStatus(String participantId, String status) {
        return componentClient.forView()
                .method(ParticipantSlotsView::getSlotsByParticipantAndStatus)
                .invoke(new ParticipantSlotsView.ParticipantStatusInput(participantId, status));
    }

    @Get("/availability/{slotId}")
    public Timeslot getSlot(String slotId) {
        return componentClient.forEventSourcedEntity(slotId)
                .method(BookingSlotEntity::getSlot)
                .invoke();
    }

    @Post("/availability/{slotId}")
    public HttpResponse markAvailable(String slotId, AvailabilityRequest request) {
        ParticipantType participantType;
        try {
            participantType = ParticipantType.valueOf(request.participantType().trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            log.warn("Bad participant type {}", request.participantType());
            throw HttpException.badRequest("invalid participant type");
        }

        log.info("Marking timeslot available for entity {}", slotId);

        componentClient.forEventSourcedEntity(slotId)
                .method(BookingSlotEntity::markSlotAvailable)
                .invoke(new Command.MarkSlotAvailable(new Participant(request.participantId(), participantType)));

        return HttpResponses.ok();
    }

    @Delete("/availability/{slotId}")
    public HttpResponse unmarkAvailable(String slotId, AvailabilityRequest request) {
        ParticipantType participantType;
        try {
            participantType = ParticipantType.valueOf(request.participantType().trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            log.warn("Bad participant type {}", request.participantType());
            throw HttpException.badRequest("invalid participant type");
        }

        log.info("Unmarking timeslot available for entity {}", slotId);

        componentClient.forEventSourcedEntity(slotId)
                .method(BookingSlotEntity::unmarkSlotAvailable)
                .invoke(new Command.UnmarkSlotAvailable(new Participant(request.participantId(), participantType)));

        return HttpResponses.ok();
    }

    private static boolean isFutureSlot(String slotId) {
        String[] p = slotId.split("-");
        var slot = LocalDateTime.of(
                Integer.parseInt(p[0]), Integer.parseInt(p[1]),
                Integer.parseInt(p[2]), Integer.parseInt(p[3]), 0);
        return slot.isAfter(LocalDateTime.now());
    }

    public record BookingRequest(
            String studentId, String aircraftId, String instructorId, String bookingId) {
    }

    public record AvailabilityRequest(String participantId, String participantType) {
    }
}
