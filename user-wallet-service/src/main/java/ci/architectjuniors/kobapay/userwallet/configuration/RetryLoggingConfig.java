package ci.architectjuniors.kobapay.userwallet.configuration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.resilience4j.core.registry.EntryAddedEvent;
import io.github.resilience4j.core.registry.EntryRemovedEvent;
import io.github.resilience4j.core.registry.EntryReplacedEvent;
import io.github.resilience4j.core.registry.RegistryEventConsumer;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Configuration
public class RetryLoggingConfig {

    @Bean
    RegistryEventConsumer<TimeLimiter> timeLimiterLogger() {
        return new RegistryEventConsumer<>() {
            @Override
            public void onEntryAddedEvent(EntryAddedEvent<TimeLimiter> event) {
                event.getAddedEntry().getEventPublisher()
                        .onTimeout(e -> log.warn("TIME LIMITER '{}' : délai dépassé, tentative annulée", e.getTimeLimiterName()))
                        .onError(e -> log.warn("TIME LIMITER '{}' : tentative en erreur | cause: {}",
                                e.getTimeLimiterName(), String.valueOf(e.getThrowable())))
                        .onSuccess(e -> log.info("TIME LIMITER '{}' : tentative terminée dans le délai", e.getTimeLimiterName()));
            }

            @Override
            public void onEntryRemovedEvent(EntryRemovedEvent<TimeLimiter> event) { }

            @Override
            public void onEntryReplacedEvent(EntryReplacedEvent<TimeLimiter> event) { }
        };
    }

    @Bean
    RegistryEventConsumer<Retry> retryLogger() {
        return new RegistryEventConsumer<>() {
            @Override
            public void onEntryAddedEvent(EntryAddedEvent<Retry> event) {
                event.getAddedEntry().getEventPublisher()
                        .onRetry(e -> log.warn("RETRY '{}' : tentative n°{} échouée, nouvelle tentative dans {} | cause: {}",
                                e.getName(), e.getNumberOfRetryAttempts(), e.getWaitInterval(),
                                String.valueOf(e.getLastThrowable())))
                        .onSuccess(e -> log.info("RETRY '{}' : succès après {} retry(s)",
                                e.getName(), e.getNumberOfRetryAttempts()))
                        .onError(e -> log.error("RETRY '{}' : ÉCHEC définitif après {} tentative(s) | cause: {}",
                                e.getName(), e.getNumberOfRetryAttempts(), String.valueOf(e.getLastThrowable())));
            }

            @Override
            public void onEntryRemovedEvent(EntryRemovedEvent<Retry> event) { }

            @Override
            public void onEntryReplacedEvent(EntryReplacedEvent<Retry> event) { }
        };
    }
}