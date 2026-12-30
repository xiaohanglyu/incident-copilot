package dev.xiaohanglyu.incidentcopilot.investigation;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.JSON;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The setup, paths, and bodies the investigation suites share. Each suite keeps its own
 * report text, sends, and assertions, so a test still shows what it does and expects.
 */
final class InvestigationRequests {

    private InvestigationRequests() {
    }

    /**
     * Reports an incident as the on-call engineer, who becomes its investigator.
     */
    static JsonNode reportIncident(Team team, String report) {
        HttpResponse<String> created = team.onCall().post(team.incidents(), report);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return json(created);
    }

    /**
     * Changes the status as the on-call engineer. The reason is left out when it is null.
     */
    static void changeIncidentStatus(Team team, JsonNode incident, String status, long version, String reason) {
        ObjectNode body = JSON.createObjectNode().put("status", status).put("version", version);

        if (reason != null) {
            body.put("reason", reason);
        }

        HttpResponse<String> changed = team.onCall().patch(incidentPath(team, incident) + "/status", body.toString());
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
    }

    static JsonNode getDefaultSession(Team team, JsonNode incident) {
        HttpResponse<String> response = team.onCall().get(sessionsPath(team, incident) + "/default");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json(response);
    }

    static String incidentPath(Team team, JsonNode incident) {
        return team.incidents() + "/" + incident.get("id").asString();
    }

    static String sessionsPath(Team team, JsonNode incident) {
        return incidentPath(team, incident) + "/investigation-sessions";
    }

    static String sessionPath(Team team, JsonNode incident, JsonNode session) {
        return sessionsPath(team, incident) + "/" + session.get("id").asString();
    }

    static String messagesPath(Team team, JsonNode incident, JsonNode session) {
        return sessionPath(team, incident, session) + "/messages";
    }

    /**
     * Where the first message goes, which creates the default session.
     */
    static String defaultMessagesPath(Team team, JsonNode incident) {
        return sessionsPath(team, incident) + "/default/messages";
    }

    static String firstMessageBody(String modelId, String prompt, long incidentVersion) {
        return JSON.createObjectNode().put("modelId", modelId).put("prompt", prompt)
                .put("incidentVersion", incidentVersion).toString();
    }

    static String followUpMessageBody(String prompt, long sessionVersion) {
        return JSON.createObjectNode().put("prompt", prompt).put("version", sessionVersion).toString();
    }

    /**
     * The provider's messages after the system prompt and the incident block (spec 011), as
     * {@code role:content}, in the order it received them.
     */
    static List<String> turnsSentToModel(JsonNode providerBody) {
        JsonNode messages = providerBody.get("messages");
        assertThat(messages.get(0).get("role").asString()).isEqualTo("system");
        assertThat(messages.get(1).get("role").asString()).isEqualTo("user");
        assertThat(messages.get(1).get("content").asString()).contains("<incident>");

        List<String> turns = new ArrayList<>();
        for (int index = 2; index < messages.size(); index++) {
            JsonNode message = messages.get(index);
            turns.add(message.get("role").asString() + ":" + message.get("content").asString());
        }
        return turns;
    }
}
