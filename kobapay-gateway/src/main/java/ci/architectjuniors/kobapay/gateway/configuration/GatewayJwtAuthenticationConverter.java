package ci.architectjuniors.kobapay.gateway.configuration;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

/**
 * Converts Keycloak realm roles and OAuth2 scopes into Spring authorities at the gateway.
 */
public class GatewayJwtAuthenticationConverter extends JwtAuthenticationConverter {

    private static final String REALM_ACCESS = "realm_access";
    private static final String ROLES = "roles";

    public GatewayJwtAuthenticationConverter() {
        setPrincipalClaimName("sub");
        setJwtGrantedAuthoritiesConverter(realmAndScopeAuthorities());
    }

    private static Converter<Jwt, Collection<GrantedAuthority>> realmAndScopeAuthorities() {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
        return jwt -> {
            Set<GrantedAuthority> authorities = new LinkedHashSet<>(scopes.convert(jwt));
            Map<String, Object> realmAccess = jwt.getClaimAsMap(REALM_ACCESS);
            if (realmAccess != null && realmAccess.get(ROLES) instanceof Collection<?> names) {
                names.stream()
                        .filter(String.class::isInstance)
                        .map(String.class::cast)
                        .filter(name -> name.equals("USER") || name.equals("ADMIN"))
                        .map(name -> new SimpleGrantedAuthority("ROLE_" + name))
                        .forEach(authorities::add);
            }
            return authorities;
        };
    }
}
