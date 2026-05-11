package io.example.application;

import static org.assertj.core.api.Assertions.assertThat;

import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import io.example.application.ParticipantSlotEntity.Event;
import io.example.domain.Participant.ParticipantType;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;

public class ParticipantSlotsViewIntegrationTest extends TestKitSupport {

    @Override
    protected TestKit.Settings testKitSettings() {
        return TestKit.Settings.DEFAULT
                .withEventSourcedEntityIncomingMessages(ParticipantSlotEntity.class);
    }

    @Test
    void markedAvailable_appearsInAvailableQuery() {
        var events = testKit.getEventSourcedEntityIncomingMessages(ParticipantSlotEntity.class);
        events.publish(
                new Event.MarkedAvailable("2025-12-10-10", "alice-view-test", ParticipantType.STUDENT),
                "2025-12-10-10-alice-view-test");

        Awaitility.await()
                .atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> {
                    var result = componentClient.forView()
                            .method(ParticipantSlotsView::getSlotsByParticipantAndStatus)
                            .invoke(new ParticipantSlotsView.ParticipantStatusInput("alice-view-test", "available"));
                    assertThat(result.slots()).hasSize(1);
                    assertThat(result.slots().get(0).slotId()).isEqualTo("2025-12-10-10");
                    assertThat(result.slots().get(0).participantId()).isEqualTo("alice-view-test");
                    assertThat(result.slots().get(0).status()).isEqualTo("available");
                });
    }

    @Test
    void bookedEvent_appearsInBookedQuery() {
        var events = testKit.getEventSourcedEntityIncomingMessages(ParticipantSlotEntity.class);
        String entityId = "2025-12-11-10-bob-view-test";
        events.publish(
                new Event.MarkedAvailable("2025-12-11-10", "bob-view-test", ParticipantType.STUDENT),
                entityId);
        events.publish(
                new Event.Booked("2025-12-11-10", "bob-view-test", ParticipantType.STUDENT, "booking-view-1"),
                entityId);

        Awaitility.await()
                .atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> {
                    var result = componentClient.forView()
                            .method(ParticipantSlotsView::getSlotsByParticipantAndStatus)
                            .invoke(new ParticipantSlotsView.ParticipantStatusInput("bob-view-test", "booked"));
                    assertThat(result.slots()).hasSize(1);
                    assertThat(result.slots().get(0).slotId()).isEqualTo("2025-12-11-10");
                    assertThat(result.slots().get(0).bookingId()).isEqualTo("booking-view-1");
                    assertThat(result.slots().get(0).status()).isEqualTo("booked");
                });
    }

    @Test
    void canceledEvent_appearsInCanceledQuery() {
        var events = testKit.getEventSourcedEntityIncomingMessages(ParticipantSlotEntity.class);
        String entityId = "2025-12-12-10-carol-view-test";
        events.publish(
                new Event.MarkedAvailable("2025-12-12-10", "carol-view-test", ParticipantType.STUDENT),
                entityId);
        events.publish(
                new Event.Booked("2025-12-12-10", "carol-view-test", ParticipantType.STUDENT, "booking-view-2"),
                entityId);
        events.publish(
                new Event.Canceled("2025-12-12-10", "carol-view-test", ParticipantType.STUDENT, "booking-view-2"),
                entityId);

        Awaitility.await()
                .atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> {
                    var booked = componentClient.forView()
                            .method(ParticipantSlotsView::getSlotsByParticipantAndStatus)
                            .invoke(new ParticipantSlotsView.ParticipantStatusInput("carol-view-test", "booked"));
                    assertThat(booked.slots()).isEmpty();

                    var canceled = componentClient.forView()
                            .method(ParticipantSlotsView::getSlotsByParticipantAndStatus)
                            .invoke(new ParticipantSlotsView.ParticipantStatusInput("carol-view-test", "canceled"));
                    assertThat(canceled.slots()).hasSize(1);
                    assertThat(canceled.slots().get(0).bookingId()).isEqualTo("booking-view-2");
                    assertThat(canceled.slots().get(0).status()).isEqualTo("canceled");
                });
    }
}
