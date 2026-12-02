package ci.architectjuniors.kobapay.userwallet.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ci.architectjuniors.kobapay.common.exception.DuplicateResourceException;
import ci.architectjuniors.kobapay.common.security.Role;
import ci.architectjuniors.kobapay.userwallet.exception.KeycloakUnavailableException;
import ci.architectjuniors.kobapay.userwallet.model.entity.UserEntity;
import ci.architectjuniors.kobapay.userwallet.service.user.ResilientUserProvisioner;
import ci.architectjuniors.kobapay.userwallet.service.user.UserProvisioner;

/** The facade only waits for the resilient provisioner and translates its failures. */
@ExtendWith(MockitoExtension.class)
class UserProvisionerTest {

    @Mock
    private ResilientUserProvisioner resilientProvisioner;

    private UserProvisioner provisioner;

    @BeforeEach
    void setUp() {
        provisioner = new UserProvisioner(resilientProvisioner);
    }

    private CompletableFuture<UserEntity> stubbed(CompletableFuture<UserEntity> outcome) {
        when(resilientProvisioner.provision(any(UUID.class), eq("Kouassi"), eq("Yoann"), eq("0712345678"),
                eq("y@mail.ci"), eq("Secret123"), eq(Role.USER)))
                .thenReturn(outcome);
        return outcome;
    }

    private UserEntity provision() {
        return provisioner.provision("Kouassi", "Yoann", "0712345678", "y@mail.ci", "Secret123", Role.USER);
    }

    @Test
    void provision_returnsTheCreatedUser() {
        UserEntity created = new UserEntity();
        stubbed(CompletableFuture.completedFuture(created));

        assertThat(provision()).isSameAs(created);
    }

    @Test
    void provision_rethrowsBusinessExceptionsAsTheyAre() {
        stubbed(CompletableFuture.failedFuture(new DuplicateResourceException("taken")));

        assertThatThrownBy(this::provision).isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void provision_whenTheTimeLimiterGivesUp_answersKeycloakUnavailable() {
        stubbed(CompletableFuture.failedFuture(new TimeoutException()));

        assertThatThrownBy(this::provision).isInstanceOf(KeycloakUnavailableException.class);
    }
}
