package io.example.application;

import akka.javasdk.agent.Agent;
import akka.javasdk.annotations.Component;
import akka.javasdk.annotations.FunctionTool;

@Component(id = "flight-conditions-agent")
public class FlightConditionsAgent extends Agent {

    public record ConditionsReport(String timeSlotId, Boolean meetsRequirements) {
    }

    private static final String SYSTEM_MESSAGE = """
            You are a flight conditions evaluator for a flight training school.
            Your job is to determine whether weather conditions meet the minimum safety requirements for flight training.

            Flight conditions MUST meet ALL of the following criteria to be approved:
            - Temperature: between -10°C and 40°C
            - Wind speed: less than 30 km/h
            - Precipitation: less than 5 mm
            - Turbulence: LOW or NONE (MODERATE or SEVERE means rejection)

            Instructions:
            1. Call the getWeatherForecast tool with the time slot ID (format YYYY-MM-DD-HH) to get the weather forecast.
            2. Evaluate all four criteria holistically.
            3. If the time slot is more than 10 days in the future, set meetsRequirements to null because conditions cannot reliably be predicted.
            4. Otherwise, set meetsRequirements to true if ALL criteria are satisfied, or false if ANY criterion fails.

            You MUST respond with ONLY a valid JSON object in this exact format, with no additional text:
            {"timeSlotId": "<the provided slot id>", "meetsRequirements": true}
            {"timeSlotId": "<the provided slot id>", "meetsRequirements": false}
            {"timeSlotId": "<the provided slot id>", "meetsRequirements": null}
            """.stripIndent();

    public Effect<ConditionsReport> query(String timeSlotId) {
        return effects()
                .systemMessage(SYSTEM_MESSAGE)
                .userMessage("Evaluate flight conditions for time slot: " + timeSlotId)
                .responseAs(ConditionsReport.class)
                .thenReply();
    }

    @FunctionTool(description = "Queries the weather conditions as they are forecasted based on the time slot ID (format YYYY-MM-DD-HH) of the training session booking")
    private String getWeatherForecast(String timeSlotId) {
        String[] parts = timeSlotId.split("-");
        int month = Integer.parseInt(parts[1]);
        int hour = Integer.parseInt(parts[3]);

        boolean isSummer = month >= 6 && month <= 8;
        boolean isWinter = month == 12 || month <= 2;
        boolean isMorning = hour >= 6 && hour <= 10;
        boolean isEvening = hour >= 17 && hour <= 21;

        if (isSummer && isMorning) {
            return "Temperature: 22°C, Wind: 10 km/h, Precipitation: 0 mm, Turbulence: NONE. "
                    + "Clear and calm summer morning — ideal for flight training.";
        } else if (isWinter && isEvening) {
            return "Temperature: -8°C, Wind: 52 km/h, Precipitation: 15 mm, Turbulence: SEVERE. "
                    + "Severe winter storm — unsafe for flight training.";
        } else if (isWinter) {
            return "Temperature: -3°C, Wind: 38 km/h, Precipitation: 9 mm, Turbulence: MODERATE. "
                    + "Poor winter conditions — not suitable for flight training.";
        } else if (isSummer) {
            return "Temperature: 27°C, Wind: 16 km/h, Precipitation: 1 mm, Turbulence: LOW. "
                    + "Good summer conditions — acceptable for flight training.";
        } else if (isMorning) {
            return "Temperature: 14°C, Wind: 11 km/h, Precipitation: 0 mm, Turbulence: NONE. "
                    + "Clear and calm morning — suitable for flight training.";
        } else {
            return "Temperature: 17°C, Wind: 20 km/h, Precipitation: 2 mm, Turbulence: LOW. "
                    + "Moderate conditions — acceptable for flight training.";
        }
    }
}
