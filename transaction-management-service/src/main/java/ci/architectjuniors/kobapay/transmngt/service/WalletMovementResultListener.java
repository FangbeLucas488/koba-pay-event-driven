package ci.architectjuniors.kobapay.transmngt.service;

import ci.architectjuniors.kobapay.common.event.WalletMovementResult;
import ci.architectjuniors.kobapay.transmngt.configuration.RabbitMqConfiguration;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class WalletMovementResultListener {

    private final WalletMovementResultHandler resultHandler;

    @RabbitListener(queues = RabbitMqConfiguration.MOVEMENT_RESULT_QUEUE)
    public void handle(WalletMovementResult result) {
        resultHandler.handle(result);
    }
}
