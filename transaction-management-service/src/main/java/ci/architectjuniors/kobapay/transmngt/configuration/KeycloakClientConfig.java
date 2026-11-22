package ci.architectjuniors.kobapay.transmngt.configuration;

import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;

import ci.architectjuniors.kobapay.common.configuration.KeycloakServiceClientProperties;
import io.netty.channel.ChannelOption;
import reactor.netty.http.client.HttpClient;

/**
 * WebClient used only to obtain the service token from Keycloak
 * (client_credentials grant).
 */
@Configuration
@EnableConfigurationProperties(KeycloakServiceClientProperties.class)
public class KeycloakClientConfig {

    @Bean
    WebClient keycloakWebClient(WebClient.Builder builder, KeycloakServiceClientProperties properties) {
        Duration timeout = properties.timeout() != null ? properties.timeout() : Duration.ofSeconds(30);
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) timeout.toMillis())
                .responseTimeout(timeout);
        return builder.clientConnector(new ReactorClientHttpConnector(httpClient)).build();
    }
}