package ci.architectjuniors.kobapay.userwallet.service.keycloak;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import ci.architectjuniors.kobapay.common.exception.DuplicateResourceException;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.configuration.properties.KeycloakProperties;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakException;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/**
 * User administration in Keycloak (Admin REST API), authenticated as the
 * service account of the admin
 * client. Keycloak is the owner of the credentials: the password is sent once
 * at creation and never stored
 * in KobaPay.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KeycloakAdminClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST_OF_MAPS = new ParameterizedTypeReference<>() {
    };
    private static final String DUPLICATE = "Téléphone ou email déjà utilisé";

    private final WebClient webClient;
    private final KeycloakProperties properties;

    private String cachedToken;
    private Instant cachedTokenExpiry = Instant.EPOCH;

    /**
     * Creates the account (enabled, permanent password, role) and returns its
     * Keycloak id. If the role can
     * not be assigned, the half-created account is removed so no orphan stays
     * behind.
     *
     * @throws DuplicateResourceException phone number (username) or email already
     *                                    used in Keycloak
     */
    public String createUser(NewKeycloakUser user) {
        Map<String, Object> body = profileBody(null, user.phoneNumber(), user.email(), user.provisioningId(),
                user.lastName(), user.firstName());
        body.put("username", user.phoneNumber());
        body.put("enabled", true);
        body.put("emailVerified", true);
        body.put("credentials", List.of(Map.of("type", "password", "value", user.password(), "temporary", false)));

        String keycloakId;
        ExistingUser existing = null;
        try {
            ResponseEntity<Void> response = webClient.post().uri(properties.adminPath() + "/users")
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .toBodilessEntity()
                    .block();
            keycloakId = idFromLocation(response == null ? null : response.getHeaders().getLocation());
        } catch (WebClientResponseException.Conflict e) {
            existing = findExistingUser(user);
            if (existing == null) {
                throw new DuplicateResourceException(DUPLICATE);
            }
            keycloakId = existing.id();
        } catch (WebClientException e) {
            if (!isTransient(e)) {
                throw failure("Could not create the user in Keycloak", e);
            }
            existing = findExistingUser(user);
            if (existing == null) {
                throw failure("Could not create the user in Keycloak", e);
            }
            keycloakId = existing.id();
        }
        if (keycloakId == null) {
            existing = findExistingUser(user);
            if (existing == null) {
                throw new KeycloakUnavailableException(
                        "Keycloak did not return the location of the new user", null);
            }
            keycloakId = existing.id();
        }

        try {
            if (existing != null && !existing.sameAttempt()) {
                // Orphan of an earlier interrupted creation (the caller already checked that
                // the KobaPay database
                // has no such user): take it over with the credentials and role of THIS
                // request.
                log.warn("Adopting orphan Keycloak user {} left by an earlier failed creation", keycloakId);
                resetPassword(keycloakId, user.password());
                replaceRole(keycloakId, user.role());
            } else {
                assignRole(keycloakId, user.role());
            }
        } catch (RuntimeException e) {
            deleteQuietly(keycloakId);
            throw e;
        }
        return keycloakId;
    }

    /**
     * Updates the login data (phone number, email) and the KobaPay id. The password
     * is never changed here.
     * Keycloak replaces ALL the attributes of the user, so {@code userId} must
     * always be sent: leaving it out
     * would erase the {@code user_id} claim from the next tokens. The provisioning
     * marker must also be retained
     * while a registration is being completed.
     */
    public void updateUser(String keycloakId, Long userId, String phoneNumber, String email, UUID provisioningId,
            String lastName, String firstName) {
        Map<String, Object> body = profileBody(userId, phoneNumber, email, provisioningId, lastName, firstName);
        body.put("username", phoneNumber);
        try {
            webClient.put().uri(properties.adminPath() + "/users/{id}", keycloakId)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .toBodilessEntity()
                    .block();
        } catch (WebClientResponseException.Conflict e) {
            throw new DuplicateResourceException(DUPLICATE);
        } catch (WebClientException e) {
            throw failure("Could not update the user in Keycloak", e);
        }
    }

    /**
     * Gives the account exactly one application role (USER or ADMIN), replacing the
     * previous one.
     */
    public void replaceRole(String keycloakId, Role newRole) {
        try {
            List<Map<String, Object>> current = webClient.get()
                    .uri(properties.adminPath() + "/users/{id}/role-mappings/realm", keycloakId)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .retrieve()
                    .bodyToMono(LIST_OF_MAPS)
                    .block();
            List<Map<String, Object>> toRemove = new ArrayList<>();
            if (current != null) {
                for (Map<String, Object> role : current) {
                    if (isApplicationRole(role.get("name")) && !newRole.name().equals(role.get("name"))) {
                        toRemove.add(role);
                    }
                }
            }
            if (!toRemove.isEmpty()) {
                webClient.method(HttpMethod.DELETE)
                        .uri(properties.adminPath() + "/users/{id}/role-mappings/realm", keycloakId)
                        .header(HttpHeaders.AUTHORIZATION, bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(toRemove)
                        .retrieve()
                        .toBodilessEntity()
                        .block();
            }
            assignRole(keycloakId, newRole);
        } catch (WebClientException e) {
            throw failure("Could not change the role in Keycloak", e);
        }
    }

    /**
     * @return nothing: deleting an account that no longer exists is not an error.
     */
    public void deleteUser(String keycloakId) {
        try {
            webClient.delete().uri(properties.adminPath() + "/users/{id}", keycloakId)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .retrieve()
                    .toBodilessEntity()
                    .block();
        } catch (WebClientResponseException.NotFound e) {
            log.debug("Keycloak user {} was already deleted", keycloakId);
        } catch (WebClientException e) {
            throw failure("Could not delete the user in Keycloak", e);
        }
    }

    /**
     * Compensation helper: never throws, the original failure matters more. A
     * cancelled attempt has its thread
     * interrupted: the flag is cleared during the call (otherwise the HTTP request
     * is aborted at once and the
     * account stays in Keycloak) then set again.
     */
    public void deleteQuietly(String keycloakId) {
        boolean interrupted = Thread.interrupted();
        try {
            deleteUser(keycloakId);
        } catch (RuntimeException e) {
            log.warn("Could not clean up Keycloak user {}; remove it manually", keycloakId, e);
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ------------------------------------------------------------------ internals

    /**
     * Builds the exception for a failed call: {@link KeycloakUnavailableException}
     * when the failure is transient
     * (so that Resilience4j may retry it), a plain {@link KeycloakException}
     * otherwise.
     */
    private static KeycloakException failure(String message, WebClientException cause) {
        return isTransient(cause) ? new KeycloakUnavailableException(message, cause)
                : new KeycloakException(message, cause);
    }

    /**
     * Transient = worth trying again: the request could not be sent or timed out
     * (network, Keycloak starting),
     * or Keycloak / its proxy answered 429, 500, 502, 503 or 504. Business errors
     * such as 400, 401, 403, 404 and
     * 409 are not retried.
     */
    private static boolean isTransient(WebClientException cause) {
        if (cause instanceof WebClientRequestException) {
            return true;
        }
        if (cause instanceof WebClientResponseException response) {
            int status = response.getStatusCode().value();
            return status == 429 || status == 500 || status == 502 || status == 503 || status == 504;
        }
        return false;
    }

    /**
     * Finds the account that blocks the creation: same username (phone number),
     * else same email. The caller has
     * already checked the KobaPay database, so an account found here that is not
     * ours is an orphan.
     *
     * @return {@code null} when nothing matches
     */
    private ExistingUser findExistingUser(NewKeycloakUser user) {
        try {
            ExistingUser found = searchUser("username", user.phoneNumber(), user);
            return found != null ? found : searchUser("email", user.email(), user);
        } catch (WebClientException e) {
            throw failure("Could not reconcile the user in Keycloak", e);
        }
    }

    private ExistingUser searchUser(String field, String value, NewKeycloakUser user) {
        List<Map<String, Object>> users = webClient.get()
                .uri(uriBuilder -> uriBuilder.path(properties.adminPath() + "/users")
                        .queryParam(field, value)
                        .queryParam("exact", true)
                        .build())
                .header(HttpHeaders.AUTHORIZATION, bearer())
                .retrieve()
                .bodyToMono(LIST_OF_MAPS)
                .block();
        if (users == null || users.isEmpty()) {
            return null;
        }
        Map<String, Object> match = users.get(0);
        if (!(match.get("id") instanceof String id) || id.isBlank()) {
            throw new KeycloakException("Keycloak returned a user without an id", null);
        }
        return new ExistingUser(id, hasProvisioningId(match, user.provisioningId()));
    }

    /**
     * @param sameAttempt created by the very same provisioning id (a retry), not by
     *                    an earlier request
     */
    private record ExistingUser(String id, boolean sameAttempt) {
    }

    private void resetPassword(String keycloakId, String password) {
        try {
            webClient.put().uri(properties.adminPath() + "/users/{id}/reset-password", keycloakId)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(Map.of("type", "password", "value", password, "temporary", false))
                    .retrieve()
                    .toBodilessEntity()
                    .block();
        } catch (WebClientException e) {
            throw failure("Could not reset the password in Keycloak", e);
        }
    }

    private static boolean hasProvisioningId(Map<String, Object> user, UUID provisioningId) {
        Object attributesValue = user.get("attributes");
        if (!(attributesValue instanceof Map<?, ?> attributes)) {
            return false;
        }
        Object value = attributes.get("provisioning_id");
        if (value instanceof List<?> values) {
            return values.stream().anyMatch(provisioningId.toString()::equals);
        }
        return provisioningId.toString().equals(value);
    }

    private void assignRole(String keycloakId, Role role) {
        try {
            Map<String, Object> representation = webClient.get()
                    .uri(properties.adminPath() + "/roles/{name}", role.name())
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .retrieve()
                    .bodyToMono(MAP)
                    .block();
            webClient.post().uri(properties.adminPath() + "/users/{id}/role-mappings/realm", keycloakId)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(List.of(representation))
                    .retrieve()
                    .toBodilessEntity()
                    .block();
        } catch (WebClientException e) {
            throw failure("Could not assign the role " + role + " in Keycloak", e);
        }
    }

    /**
     * Authentication data plus the display names, so the Keycloak console and the
     * tokens stay readable.
     * 
     * @param userId KobaPay id, {@code null} at creation (it does not exist before
     *               the database insert)
     */
    private static Map<String, Object> profileBody(Long userId, String phoneNumber, String email,
            UUID provisioningId, String lastName, String firstName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("firstName", firstName);
        body.put("lastName", lastName);
        // Declared in the realm user profile; only phone_number and user_id are mapped
        // to token claims.
        Map<String, List<String>> attributes = new LinkedHashMap<>();
        attributes.put("phone_number", List.of(phoneNumber));
        if (userId != null) {
            attributes.put("user_id", List.of(String.valueOf(userId)));
        }
        if (provisioningId != null) {
            attributes.put("provisioning_id", List.of(provisioningId.toString()));
        }
        body.put("attributes", attributes);
        return body;
    }

    private static boolean isApplicationRole(Object name) {
        for (Role role : Role.values()) {
            if (role.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static String idFromLocation(URI location) {
        if (location == null) {
            return null;
        }
        String path = location.getPath();
        String keycloakId = path.substring(path.lastIndexOf('/') + 1);
        return keycloakId.isBlank() ? null : keycloakId;
    }

    private String bearer() {
        return "Bearer " + adminToken();
    }

    /**
     * Service-account token (client credentials), cached until shortly before it
     * expires.
     */
    private synchronized String adminToken() {
        if (cachedToken != null && Instant.now().isBefore(cachedTokenExpiry.minusSeconds(30))) {
            return cachedToken;
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", properties.adminClientId());
        form.add("client_secret", properties.adminClientSecret());
        try {
            Map<String, Object> body = webClient.post().uri(properties.openIdPath() + "/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(BodyInserters.fromFormData(form))
                    .retrieve()
                    .bodyToMono(MAP)
                    .block();
            if (body == null || !(body.get("access_token") instanceof String token)) {
                throw new KeycloakException("Unexpected admin token response from Keycloak", null);
            }
            long expiresIn = body.get("expires_in") instanceof Number n ? n.longValue() : 60L;
            cachedToken = token;
            cachedTokenExpiry = Instant.now().plusSeconds(expiresIn);
            return token;
        } catch (WebClientException e) {
            throw failure("Could not obtain the Keycloak admin token (check the admin client secret)", e);
        }
    }
}
