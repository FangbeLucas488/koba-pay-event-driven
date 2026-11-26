package ci.architectjuniors.kobapay.common.messaging;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.context.SmartLifecycle;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Runs the {@link DeadLetterReplayer} periodically, on its own thread, for as long as the application is up.
 * A failed run (broker or Keycloak down) is logged and retried at the next tick: the job never dies.
 */
@Slf4j
@RequiredArgsConstructor
public class DeadLetterRetryJob implements SmartLifecycle {

    private final DeadLetterReplayer replayer;
    private final List<DeadLetterRoute> routes;
    private final Duration interval;

    private ScheduledExecutorService executor;

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "dead-letter-retry");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::runOnce, interval.toMillis(), interval.toMillis(),
                TimeUnit.MILLISECONDS);
        log.info("Dead letter retry started: every {} for {}", interval, routes);
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }

    private void runOnce() {
        for (DeadLetterRoute route : routes) {
            try {
                replayer.replay(route);
            } catch (RuntimeException failure) {
                log.warn("Dead letter retry of {} failed, will try again: {}", route.deadLetterQueue(),
                        failure.toString());
            }
        }
    }
}
