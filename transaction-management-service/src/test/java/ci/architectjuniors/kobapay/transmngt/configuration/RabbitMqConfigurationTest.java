package ci.architectjuniors.kobapay.transmngt.configuration;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RabbitMqConfigurationTest {

    @Test
    void declaresTheWalletCommandQueueAsDurableAndBoundToItsRoutingKey() {
        RabbitMqConfiguration configuration = new RabbitMqConfiguration();

        var queue = configuration.walletMovementCommandQueue();
        var binding = configuration.walletMovementCommandBinding(
                queue, configuration.kobaPayEventsExchange());

        assertThat(queue.getName()).isEqualTo(RabbitMqConfiguration.MOVEMENT_COMMAND_QUEUE);
        assertThat(queue.isDurable()).isTrue();
        assertThat(binding.getRoutingKey()).isEqualTo(RabbitMqConfiguration.MOVEMENT_COMMAND_ROUTING_KEY);
    }
}
