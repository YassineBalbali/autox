package com.autox.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Firebase Cloud Messaging, HTTP v1 API, with an OAuth token from the service account
 * (docs/features-plan.md, 4.2). No Firebase Admin SDK: its dependency tree is large for one call,
 * and the container has 512 MB. The JWT is signed with the library Spring Security already brings.
 *
 * <p>The access token lasts an hour and is reused until five minutes before it ends. Nothing here
 * logs a token, a key or a payload.
 */
public class FcmPushSender implements PushSender {

    static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private static final Duration RENEW_BEFORE = Duration.ofMinutes(5);

    private final HttpClient http;
    private final ObjectMapper json;
    private final Clock clock;
    private final String sendUrl;
    private final String tokenUrl;
    private final Duration timeout;
    private final String clientEmail;
    private final PrivateKey privateKey;

    private String accessToken;
    private Instant accessTokenEnds = Instant.EPOCH;

    public FcmPushSender(PushProperties properties, ObjectMapper json, Clock clock) {
        this.json = json;
        this.clock = clock;
        this.timeout = properties.timeout();
        this.http = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
        this.sendUrl = properties.fcmBaseUrl() + "/v1/projects/" + properties.fcmProjectId() + "/messages:send";
        this.tokenUrl = properties.tokenUrl();
        JsonNode key = readKey(properties.fcmCredentials(), json);
        this.clientEmail = key.path("client_email").asText();
        this.privateKey = privateKey(key.path("private_key").asText());
    }

    @Override
    public Outcome send(Notification notification) {
        HttpResponse<String> response = post(sendUrl, "application/json", body(notification), true);
        if (response.statusCode() == 401) {
            // The token was revoked or the clock moved: a fresh one, once.
            synchronized (this) {
                accessTokenEnds = Instant.EPOCH;
            }
            response = post(sendUrl, "application/json", body(notification), true);
        }
        int status = response.statusCode();
        if (status / 100 == 2) {
            return Outcome.SENT;
        }
        String code = errorCode(response.body());
        if (status == 404 || "UNREGISTERED".equals(code) || "SENDER_ID_MISMATCH".equals(code)
                || (status == 400 && "INVALID_ARGUMENT".equals(code) && mentionsToken(response.body()))) {
            return Outcome.TOKEN_GONE;
        }
        if (status == 403) {
            // Not the phone's token (SENDER_ID_MISMATCH is handled above): the service account may
            // not send. Seen in the final QA with the deprecated « Firebase Cloud Messaging Admin »
            // role. Still retried, so the pushes go out once the role is fixed.
            throw new PushDeliveryException("FCM refused the request (403) — check the service account's role: it"
                    + " needs roles/firebasecloudmessaging.admin (« Administrateur de l'API Firebase Cloud"
                    + " Messaging »), see docs/firebase-setup.md section 6" + (code == null ? "" : " [" + code + "]"));
        }
        throw new PushDeliveryException("FCM answered " + status + (code == null ? "" : " " + code));
    }

    private String body(Notification notification) {
        Map<String, Object> android = new LinkedHashMap<>();
        android.put("priority", "high");
        android.put("collapse_key", notification.tag());
        android.put("notification", Map.of("channel_id", notification.channel(), "tag", notification.tag()));
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("token", notification.token());
        message.put("notification", Map.of("title", notification.title(), "body", notification.body()));
        message.put("data", notification.data());
        message.put("android", android);
        try {
            return json.writeValueAsString(Map.of("message", message));
        } catch (IOException e) {
            throw new IllegalStateException("Notification could not be written", e);
        }
    }

    private HttpResponse<String> post(String url, String contentType, String body, boolean authorised) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (authorised) {
            request.header("Authorization", "Bearer " + accessToken());
        }
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new PushDeliveryException("FCM unreachable: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PushDeliveryException("Interrupted");
        }
    }

    private synchronized String accessToken() {
        Instant now = clock.instant();
        if (accessToken != null && now.isBefore(accessTokenEnds.minus(RENEW_BEFORE))) {
            return accessToken;
        }
        String assertion = assertion(now);
        String form = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.UTF_8)
                + "&assertion=" + URLEncoder.encode(assertion, StandardCharsets.UTF_8);
        HttpResponse<String> response = post(tokenUrl, "application/x-www-form-urlencoded", form, false);
        if (response.statusCode() / 100 != 2) {
            throw new PushDeliveryException("Google OAuth answered " + response.statusCode());
        }
        try {
            JsonNode answer = json.readTree(response.body());
            accessToken = answer.path("access_token").asText(null);
            accessTokenEnds = now.plusSeconds(answer.path("expires_in").asLong(3600));
        } catch (IOException e) {
            throw new PushDeliveryException("Google OAuth answer unreadable");
        }
        if (accessToken == null) {
            throw new PushDeliveryException("Google OAuth gave no token");
        }
        return accessToken;
    }

    private String assertion(Instant now) {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(clientEmail)
                .audience(tokenUrl)
                .claim("scope", SCOPE)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(Duration.ofHours(1))))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        try {
            jwt.sign(new RSASSASigner(privateKey));
        } catch (JOSEException e) {
            throw new IllegalStateException("The service account's key cannot sign", e);
        }
        return jwt.serialize();
    }

    private String errorCode(String body) {
        try {
            JsonNode error = json.readTree(body).path("error");
            for (JsonNode detail : error.path("details")) {
                if (detail.hasNonNull("errorCode")) {
                    return detail.get("errorCode").asText();
                }
            }
            return error.path("status").asText(null);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static boolean mentionsToken(String body) {
        return body != null && body.toLowerCase().contains("registration token");
    }

    static JsonNode readKey(String base64, ObjectMapper json) {
        try {
            return json.readTree(Base64.getDecoder().decode(base64.trim()));
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException(
                    "AUTOX_PUSH_FCM_CREDENTIALS is not the base64 of a service account's JSON key (docs/firebase-setup.md, step 6)");
        }
    }

    static PrivateKey privateKey(String pem) {
        String base64 = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("The service account's private key cannot be read");
        }
    }
}
