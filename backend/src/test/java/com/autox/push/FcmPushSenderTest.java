package com.autox.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The real FCM client against a local server standing in for Google's two endpoints. */
class FcmPushSenderTest {

    private final ObjectMapper json = new ObjectMapper();
    private HttpServer server;
    private KeyPair keys;
    private final List<String> tokenRequests = new CopyOnWriteArrayList<>();
    private final List<Map<String, String>> sends = new CopyOnWriteArrayList<>();
    private final Deque<int[]> sendStatuses = new ArrayDeque<>();
    private final Deque<String> sendBodies = new ArrayDeque<>();

    @BeforeEach
    void start() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> {
            tokenRequests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(exchange, 200, "{\"access_token\":\"access-" + tokenRequests.size() + "\",\"expires_in\":3600}");
        });
        server.createContext("/v1/projects/autox-test/messages:send", exchange -> {
            sends.add(Map.of("authorization", exchange.getRequestHeaders().getFirst("Authorization"),
                    "body", new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            int[] status = sendStatuses.isEmpty() ? new int[] {200} : sendStatuses.poll();
            String body = sendBodies.isEmpty() ? "{\"name\":\"projects/autox-test/messages/1\"}" : sendBodies.poll();
            reply(exchange, status[0], body);
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    @DisplayName("signs a token request with the service account's key, then sends with the access token")
    void sends() throws Exception {
        FcmPushSender sender = sender();
        assertThat(sender.send(notification())).isEqualTo(PushSender.Outcome.SENT);

        String assertion = URLDecoder.decode(tokenRequests.getFirst().replaceFirst(".*assertion=", ""), StandardCharsets.UTF_8);
        SignedJWT jwt = SignedJWT.parse(assertion);
        assertThat(jwt.verify(new RSASSAVerifier((RSAPublicKey) keys.getPublic()))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("autox-push@autox-test.iam.gserviceaccount.com");
        assertThat(jwt.getJWTClaimsSet().getStringClaim("scope")).isEqualTo(FcmPushSender.SCOPE);

        assertThat(sends.getFirst().get("authorization")).isEqualTo("Bearer access-1");
        JsonNode message = json.readTree(sends.getFirst().get("body")).get("message");
        assertThat(message.get("token").asText()).isEqualTo("phone-token");
        assertThat(message.get("notification").get("title").asText()).isEqualTo("Nouveau message");
        assertThat(message.get("data").get("conversationId").asText()).isEqualTo("c-1");
        assertThat(message.get("android").get("notification").get("channel_id").asText()).isEqualTo("messages");
        assertThat(message.get("android").get("notification").get("tag").asText()).isEqualTo("conversation:c-1");

        // The access token is reused within its hour.
        sender.send(notification());
        assertThat(tokenRequests).hasSize(1);
    }

    @Test
    @DisplayName("UNREGISTERED and a token from another project mean the phone is gone")
    void tokenGone() {
        FcmPushSender sender = sender();
        sendStatuses.add(new int[] {404});
        sendBodies.add(error("NOT_FOUND", "UNREGISTERED"));
        assertThat(sender.send(notification())).isEqualTo(PushSender.Outcome.TOKEN_GONE);
        sendStatuses.add(new int[] {403});
        sendBodies.add(error("PERMISSION_DENIED", "SENDER_ID_MISMATCH"));
        assertThat(sender.send(notification())).isEqualTo(PushSender.Outcome.TOKEN_GONE);
    }

    @Test
    @DisplayName("429 and 5xx are worth trying again; the message says the status, never the token")
    void retry() {
        FcmPushSender sender = sender();
        sendStatuses.add(new int[] {503});
        sendBodies.add(error("UNAVAILABLE", "UNAVAILABLE"));
        assertThatThrownBy(() -> sender.send(notification()))
                .isInstanceOf(PushDeliveryException.class)
                .hasMessage("FCM answered 503 UNAVAILABLE")
                .hasMessageNotContaining("phone-token");
    }

    @Test
    @DisplayName("a 403 that is not about the phone says to check the service account's role")
    void permissionDenied() {
        FcmPushSender sender = sender();
        sendStatuses.add(new int[] {403});
        sendBodies.add("{\"error\":{\"code\":403,\"message\":\"Permission 'cloudmessaging.messages.create' denied\","
                + "\"status\":\"PERMISSION_DENIED\"}}");
        assertThatThrownBy(() -> sender.send(notification()))
                .isInstanceOf(PushDeliveryException.class)
                .hasMessageStartingWith("FCM refused the request (403) — check the service account's role")
                .hasMessageContaining("roles/firebasecloudmessaging.admin")
                .hasMessageNotContaining("phone-token");
    }

    @Test
    @DisplayName("a 401 fetches a new access token once")
    void reauthorises() {
        FcmPushSender sender = sender();
        sendStatuses.add(new int[] {401});
        sendBodies.add(error("UNAUTHENTICATED", "THIRD_PARTY_AUTH_ERROR"));
        assertThat(sender.send(notification())).isEqualTo(PushSender.Outcome.SENT);
        assertThat(tokenRequests).hasSize(2);
        assertThat(sends.getLast().get("authorization")).isEqualTo("Bearer access-2");
    }

    @Test
    @DisplayName("a key that is not a service account's JSON fails at startup with where to look")
    void badKey() {
        PushProperties properties = new PushProperties(true, "autox-test", "pas-du-base64", null, null, null, null, null);
        assertThatThrownBy(() -> new FcmPushSender(properties, json, Clock.systemUTC()))
                .hasMessageContaining("docs/firebase-setup.md");
    }

    private FcmPushSender sender() {
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(keys.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        String key;
        try {
            key = json.writeValueAsString(Map.of("type", "service_account",
                    "client_email", "autox-push@autox-test.iam.gserviceaccount.com", "private_key", pem));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        PushProperties properties = new PushProperties(true, "autox-test",
                Base64.getEncoder().encodeToString(key.getBytes(StandardCharsets.UTF_8)), base, base + "/token",
                Duration.ofSeconds(5), null, null);
        return new FcmPushSender(properties, json, Clock.systemUTC());
    }

    private static PushSender.Notification notification() {
        return new PushSender.Notification("phone-token", "messages", "conversation:c-1", "Nouveau message",
                "À propos de : Peugeot 208", Map.of("kind", "MESSAGE", "conversationId", "c-1"), "ref-1");
    }

    private static String error(String status, String code) {
        return "{\"error\":{\"code\":0,\"status\":\"" + status + "\",\"details\":[{\"@type\":"
                + "\"type.googleapis.com/google.firebase.fcm.v1.FcmError\",\"errorCode\":\"" + code + "\"}]}}";
    }

    private static void reply(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
