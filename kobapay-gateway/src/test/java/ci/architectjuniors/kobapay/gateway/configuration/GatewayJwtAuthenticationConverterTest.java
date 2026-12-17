package ci.architectjuniors.kobapay.gateway.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class GatewayJwtAuthenticationConverterTest {

    @Test
    void addsRealmRolesAndScopesAsAuthorities() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("keycloak-user")
                .claim("realm_access", Map.of("roles", List.of("USER", "ADMIN")))
                .claim("scope", "transfer:send wallet:credit")
                .build();

        var authentication = new GatewayJwtAuthenticationConverter().convert(jwt);

        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_USER", "ROLE_ADMIN", "SCOPE_transfer:send", "SCOPE_wallet:credit");
    }
}
