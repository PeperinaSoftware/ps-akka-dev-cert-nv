package io.example.api;

import static org.assertj.core.api.Assertions.assertThat;

import akka.http.javadsl.model.StatusCodes;
import akka.javasdk.JsonSupport;
import akka.javasdk.testkit.TestKit;
import akka.javasdk.testkit.TestKitSupport;
import akka.javasdk.testkit.TestModelProvider;
import io.example.api.FlightEndpoint.AvailabilityRequest;
import io.example.api.FlightEndpoint.BookingRequest;
import io.example.application.FlightConditionsAgent;
import io.example.domain.Timeslot;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class FlightEndpointIntegrationTest extends TestKitSupport {

    private final TestModelProvider agentModel = new TestModelProvider();

    private static final String SLOT_ID = "2030-06-15-10";
    private static final String STUDENT_ID = "alice-it";
    private static final String AIRCRAFT_ID = "superplane-it";
    private static final String INSTRUCTOR_ID = "superteacher-it";
    private static final String BOOKING_ID = "booking-it-1";

    @Override
    protected TestKit.Settings testKitSettings() {
        return TestKit.Settings.DEFAULT
                .withModelProvider(FlightConditionsAgent.class, agentModel);
    }

    @BeforeEach
    void setUp() {
        agentModel.fixedResponse(JsonSupport.encodeToString(
                new FlightConditionsAgent.ConditionsReport(SLOT_ID, true)));
    }

    @Test
    void fullLifecycle_markBookCancelAndVerifyEmpty() {
        // Mark 3 participants available
        var markStudent = httpClient.POST("/flight/availability/" + SLOT_ID)
                .withRequestBody(new AvailabilityRequest(STUDENT_ID, "student"))
                .invoke();
        assertThat(markStudent.status()).isEqualTo(StatusCodes.OK);

        var markAircraft = httpClient.POST("/flight/availability/" + SLOT_ID)
                .withRequestBody(new AvailabilityRequest(AIRCRAFT_ID, "aircraft"))
                .invoke();
        assertThat(markAircraft.status()).isEqualTo(StatusCodes.OK);

        var markInstructor = httpClient.POST("/flight/availability/" + SLOT_ID)
                .withRequestBody(new AvailabilityRequest(INSTRUCTOR_ID, "instructor"))
                .invoke();
        assertThat(markInstructor.status()).isEqualTo(StatusCodes.OK);

        // Verify slot has 3 available participants
        var slot = httpClient.GET("/flight/availability/" + SLOT_ID)
                .responseBodyAs(Timeslot.class)
                .invoke();
        assertThat(slot.body().available()).hasSize(3);

        // Book the slot
        var booking = httpClient.POST("/flight/bookings/" + SLOT_ID)
                .withRequestBody(new BookingRequest(STUDENT_ID, AIRCRAFT_ID, INSTRUCTOR_ID, BOOKING_ID))
                .invoke();
        assertThat(booking.status()).isEqualTo(StatusCodes.CREATED);

        // Wait for consumer to propagate booking event to participant slot view
        Awaitility.await()
                .atMost(15, TimeUnit.SECONDS)
                .untilAsserted(() -> {
                    var bookedSlots = httpClient.GET("/flight/slots/" + STUDENT_ID + "/booked")
                            .responseBodyAs(io.example.application.ParticipantSlotsView.SlotList.class)
                            .invoke();
                    assertThat(bookedSlots.body().slots()).hasSize(1);
                    assertThat(bookedSlots.body().slots().get(0).bookingId()).isEqualTo(BOOKING_ID);
                });

        // Cancel the booking
        var cancel = httpClient.DELETE("/flight/bookings/" + SLOT_ID + "/" + BOOKING_ID)
                .invoke();
        assertThat(cancel.status()).isEqualTo(StatusCodes.OK);

        // Verify slot is now empty
        var emptySlot = httpClient.GET("/flight/availability/" + SLOT_ID)
                .responseBodyAs(Timeslot.class)
                .invoke();
        assertThat(emptySlot.body().available()).isEmpty();
        assertThat(emptySlot.body().bookings()).isEmpty();
    }

    @Test
    void createBooking_rejectsPastSlot() {
        var response = httpClient.POST("/flight/bookings/2020-01-01-10")
                .withRequestBody(new BookingRequest(STUDENT_ID, AIRCRAFT_ID, INSTRUCTOR_ID, "past-booking"))
                .invoke();
        assertThat(response.status()).isEqualTo(StatusCodes.BAD_REQUEST);
    }

    @Test
    void createBooking_rejectsMissingParticipant() {
        String slotId = "2030-07-20-09";
        agentModel.fixedResponse(JsonSupport.encodeToString(
                new FlightConditionsAgent.ConditionsReport(slotId, true)));

        // Only mark student — no aircraft or instructor
        httpClient.POST("/flight/availability/" + slotId)
                .withRequestBody(new AvailabilityRequest("solo-student", "student"))
                .invoke();

        var response = httpClient.POST("/flight/bookings/" + slotId)
                .withRequestBody(new BookingRequest("solo-student", "missing-aircraft", "missing-instructor", "bad-booking"))
                .invoke();
        assertThat(response.status()).isEqualTo(StatusCodes.BAD_REQUEST);
    }

    @Test
    void createBooking_rejectsBadFlightConditions() {
        String slotId = "2030-08-10-09";
        agentModel.fixedResponse(JsonSupport.encodeToString(
                new FlightConditionsAgent.ConditionsReport(slotId, false)));

        // Mark all participants available
        httpClient.POST("/flight/availability/" + slotId)
                .withRequestBody(new AvailabilityRequest("student-wx", "student"))
                .invoke();
        httpClient.POST("/flight/availability/" + slotId)
                .withRequestBody(new AvailabilityRequest("aircraft-wx", "aircraft"))
                .invoke();
        httpClient.POST("/flight/availability/" + slotId)
                .withRequestBody(new AvailabilityRequest("instructor-wx", "instructor"))
                .invoke();

        var response = httpClient.POST("/flight/bookings/" + slotId)
                .withRequestBody(new BookingRequest("student-wx", "aircraft-wx", "instructor-wx", "wx-booking"))
                .invoke();
        assertThat(response.status()).isEqualTo(StatusCodes.BAD_REQUEST);
    }
}
