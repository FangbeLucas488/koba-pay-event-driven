package ci.architectjuniors.kobapay.common.messaging;

/**
 * Where the retry job takes the messages from and where it puts them back.
 *
 * @param mainQueue       queue the replayed messages are meant for; the job only runs when it is empty
 * @param deadLetterQueue queue the overflowed messages are taken from
 * @param exchange        exchange a replayed message is published to
 * @param routingKey      routing key of a replayed message (the one that reaches {@code mainQueue})
 */
public record DeadLetterRoute(
        String mainQueue,
        String deadLetterQueue,
        String exchange,
        String routingKey) {
}
