package ci.architectjuniors.kobapay.gateway.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;

class GatewayPropertiesTest {

    @Test
    void wildcardOriginIsRejected() {
        assertThat(violationsFor(List.of("*")))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("allowedOrigins[0].<list element>");
    }

    @Test
    void explicitAngularOriginIsAccepted() {
        assertThat(violationsFor(List.of("http://localhost:4200")))
                .extracting(violation -> violation.getPropertyPath().toString())
                .doesNotContain("allowedOrigins[0].<list element>");
    }

    private static Set<ConstraintViolation<GatewayProperties>> violationsFor(List<String> origins) {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validateValue(GatewayProperties.class, "allowedOrigins", origins);
        }
    }
}
