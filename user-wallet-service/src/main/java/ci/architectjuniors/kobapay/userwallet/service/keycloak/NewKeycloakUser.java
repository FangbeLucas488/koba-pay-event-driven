package ci.architectjuniors.kobapay.userwallet.service.keycloak;

import java.util.UUID;

import ci.architectjuniors.kobapay.common.security.Role;

/**
 * What KobaPay hands over to Keycloak when an account is created: only what
 * authentication needs
 * (username = normalized phone number, email, password, role) plus a private
 * provisioning marker used to
 * reconcile a create request whose response was lost. Names stay in the KobaPay
 * database.
 */
public record NewKeycloakUser(String phoneNumber, String email, String password, Role role, UUID provisioningId,
        String lastName, String firstName) {

    @Override
    public String toString() { // never expose the password in logs
        return "NewKeycloakUser[phoneNumber=" + phoneNumber + ", role=" + role + ", password=***, provisioningId="
                + provisioningId + ", lastName=" +lastName + ", firstName=" + firstName + "]";
    }
}
