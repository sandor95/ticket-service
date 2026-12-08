package hu.otp.ticket.service.system;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

// NOTE: the clients of the scenarios: users through main-api or one ticket-api pod, OTHER-RESELLER at the partner, and
// the delayed /pay request that reaches core-api directly
final class Api {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    Answer reserve(User user, long eventId) {
        return reserve(user, eventId, Map.of());
    }

    Answer reserve(User user, long eventId, Map<String, String> headers) {
        return send(HttpRequest.newBuilder(reservationUri(user, eventId)).header("x-user-token", user.token())
                               .POST(HttpRequest.BodyPublishers.noBody()), headers);
    }

    Answer reserveWithTokenHeaders(User user, long eventId, String... tokenHeaders) {
        HttpRequest.Builder request = HttpRequest.newBuilder(reservationUri(user, eventId));
        for (String tokenHeader : tokenHeaders) {
            request.header(tokenHeader, user.token());
        }
        return send(request.POST(HttpRequest.BodyPublishers.noBody()));
    }

    private static URI reservationUri(User user, long eventId) {
        String query = "/reservation?eventid=" + eventId + "&seatcode=S1&userid=" + user.id() + "&cardid=" + user.card();
        return URI.create(Landscape.MAIN.url() + query);
    }

    Answer reserveAt(ServiceContainer ticketPod, User user, long eventId) {
        String path = "/reserve/event/@" + eventId + "/seat/@S1?userid=" + user.id() + "&cardid=" + user.card();
        return send(HttpRequest.newBuilder(URI.create(ticketPod.url() + path)).header("x-user-token", user.token())
                               .POST(HttpRequest.BodyPublishers.noBody()));
    }

    Answer otherReseller(String operation, long eventId, String transactionId) {
        String body = "cancel".equals(operation) ? "{\"reason\":\"cancelled by other reseller\"}" : "";
        String path = "/" + operation + "/event/" + eventId + "/seat/S1";
        return send(HttpRequest.newBuilder(URI.create(Landscape.PARTNER_A.url() + path))
                               .header("x-api-name", "OTHER-RESELLER")
                               .header("x-api-key", Landscape.OTHER_RESELLER_KEY)
                               .header("x-transaction-id", transactionId)
                               .header("Content-Type", "application/json")
                               .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    Answer pay(User user, String transactionId) {
        String body = "{\"userId\":" + user.id() + ",\"cardId\":\"" + user.card() + "\",\"amount\":2000,\"currency\":\"HUF\","
                      + "\"paymentTransactionId\":\"" + transactionId + "\"}";
        return send(HttpRequest.newBuilder(URI.create(Landscape.CORE_A.url() + "/pay")).header("x-user-token", user.token())
                               .header("Content-Type", "application/json")
                               .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    private Answer send(HttpRequest.Builder request) {
        return send(request, Map.of());
    }

    private Answer send(HttpRequest.Builder request, Map<String, String> headers) {
        headers.forEach(request::header);
        try {
            HttpResponse<String> response = client.send(request.timeout(TIMEOUT).build(), HttpResponse.BodyHandlers.ofString());
            String body = response.body().isBlank() ? "{}" : response.body();
            return new Answer(response.statusCode(), JSON.readTree(body), response.headers());
        } catch (IOException ex) {
            throw new IllegalStateException("Request failed: " + request.build().uri(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Request interrupted", ex);
        }
    }
}
