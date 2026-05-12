package io.example.application;

import akka.javasdk.agent.Agent;
import akka.javasdk.annotations.Component;

@Component(id = "flight-conditions-agent")
public class FlightConditionsAgent extends Agent {

    public record ConditionsReport(String timeSlotId, Boolean meetsRequirements) {
    }

    private static final String SYSTEM_MESSAGE = """
            You are a flight conditions evaluator for a flight training school.
            Your job is to determine whether weather conditions meet the minimum VFR safety requirements for flight training.

            Flight conditions MUST meet ALL of the following criteria to be approved:
            - Visibility: at least 3 statute miles
            - Ceiling: at least 1500 feet AGL
            - Wind speed: less than 25 knots
            - No thunderstorms within 20 miles

            Evaluate the forecast provided by the user and set meetsRequirements to true if ALL criteria are satisfied, or false if ANY criterion fails.

            You MUST respond with ONLY a valid JSON object in this exact format, with no additional text:
            {"timeSlotId": "<the provided slot id>", "meetsRequirements": true}
            {"timeSlotId": "<the provided slot id>", "meetsRequirements": false}
            """.stripIndent();

    public Effect<ConditionsReport> query(String timeSlotId) {
        String forecast = getWeatherForecast(timeSlotId);
        return effects()
                .systemMessage(SYSTEM_MESSAGE)
                .userMessage("Evaluate flight conditions for time slot: " + timeSlotId + "\n\nForecast: " + forecast)
                .responseAs(ConditionsReport.class)
                .thenReply();
    }

    private String getWeatherForecast(String timeSlotId) {
        String[] parts = timeSlotId.split("-");
        int hour = Integer.parseInt(parts[3]);

        boolean isDaytime = hour >= 6 && hour <= 18;

        if (isDaytime) {
            return "Visibility: 10 miles, Ceiling: 5000 ft AGL, Wind: 8 knots, No thunderstorms. "
                    + "Clear daytime conditions — suitable for VFR flight training.";
        } else {
            return "Visibility: 1 mile, Ceiling: 800 ft AGL, Wind: 30 knots, Thunderstorm activity nearby. "
                    + "Poor nighttime conditions — below VFR minimums for flight training.";
        }
    }
}
