package com.autox.push;

import com.autox.api.error.ApiException;
import com.autox.favourite.FavouritesProperties;
import com.autox.user.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Push notifications (docs/features-plan.md, section 4). The app registers its phone after
 * sign-in and removes it at sign-out. Unless {@code AUTOX_PUSH_ENABLED} is on, the capabilities say
 * so and everything else is 404.
 */
@RestController
@Tag(name = "Push", description = "Notifications on the Android app. Off, the capabilities say unavailable "
        + "and the other endpoints are 404.")
public class PushController {

    private final PushProperties properties;
    private final PushDevices devices;
    private final NotificationSettings settings;
    private final FavouritesProperties favourites;

    public PushController(PushProperties properties, PushDevices devices, NotificationSettings settings,
                          FavouritesProperties favourites) {
        this.properties = properties;
        this.devices = devices;
        this.settings = settings;
        this.favourites = favourites;
    }

    @Schema(name = "PushCapabilities")
    public record Capabilities(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean available) {
    }

    @Schema(name = "PushDeviceRequest", description = "The phone's FCM registration token, and the app's version.")
    public record DeviceRequest(@NotBlank @Size(max = 4096) String token, @Size(max = 40) String appVersion) {
    }

    @Schema(name = "PushDeviceRemoval")
    public record DeviceRemoval(@NotBlank @Size(max = 4096) String token) {
    }

    /** Whether the app may offer notifications. Public; always 200. */
    @Operation(operationId = "pushCapabilities")
    @GetMapping("/api/v1/push/capabilities")
    public Capabilities capabilities() {
        return new Capabilities(properties.enabled());
    }

    /** Registers or refreshes this phone for the signed-in person; idempotent. */
    @Operation(operationId = "registerPushDevice")
    @SecurityRequirement(name = "bearerAuth")
    @PutMapping("/api/v1/me/devices")
    public ResponseEntity<Void> register(@AuthenticationPrincipal Jwt token, @Valid @RequestBody DeviceRequest request) {
        requireOn();
        devices.register(CurrentUser.id(token), request.token(), request.appVersion());
        return ResponseEntity.noContent().build();
    }

    /** Sign-out on this phone: it stops being notified for this person. A POST so the token is never in a URL. */
    @Operation(operationId = "removePushDevice")
    @SecurityRequirement(name = "bearerAuth")
    @PostMapping("/api/v1/me/devices/remove")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal Jwt token, @Valid @RequestBody DeviceRemoval request) {
        requireOn();
        devices.remove(CurrentUser.id(token), request.token());
        return ResponseEntity.noContent().build();
    }

    /** The person's notification switches. There while push or favourites on the account is on. */
    @Operation(operationId = "notificationSettings")
    @SecurityRequirement(name = "bearerAuth")
    @GetMapping("/api/v1/me/notifications")
    public NotificationSettings.Settings notificationSettings(@AuthenticationPrincipal Jwt token) {
        requireSettingsOn();
        return settings.of(CurrentUser.id(token));
    }

    @Operation(operationId = "updateNotificationSettings")
    @SecurityRequirement(name = "bearerAuth")
    @PutMapping("/api/v1/me/notifications")
    public NotificationSettings.Settings updateNotificationSettings(@AuthenticationPrincipal Jwt token,
                                                                    @RequestBody NotificationSettings.Update update) {
        requireSettingsOn();
        return settings.update(CurrentUser.id(token), update);
    }

    /** The price-drop e-mail is a setting too, so the switches outlive push being off. */
    private void requireSettingsOn() {
        if (!properties.enabled() && !favourites.enabled()) {
            throw ApiException.notFound("Push");
        }
    }

    private void requireOn() {
        if (!properties.enabled()) {
            throw ApiException.notFound("Push");
        }
    }
}
