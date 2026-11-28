package ci.architectjuniors.kobapay.common.messaging;

import java.util.concurrent.ScheduledFuture;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import lombok.extern.slf4j.Slf4j;

/**
 * Runs {@link DeadLetterReplayer} at a fixed interval, and can be stopped and started again.
 *
 * <p>The stop point of the job:
 * <ul>
 *   <li>{@link #stop()}: no new run starts; a run already in progress finishes its current message (its RabbitMQ
 *       transaction is never interrupted). It is called automatically when the application shuts down;</li>
 *   <li>{@link #start()}: resumes the runs (the first one starts immediately);</li>
 *   <li>{@code koba-pay.messaging.retry.enabled=false}: the job does not start with the application.</li>
 * </ul>
 * There is a single scheduler thread and the delay is counted from the END of a run, so two runs never overlap.
 */
@Slf4j
public class DeadLetterRetryScheduler implements SmartLifecycle, DisposableBean {

    private final DeadLetterReplayer replayer;
    private final DeadLetterRetryProperties properties;
    private final ThreadPoolTaskScheduler taskScheduler;
    private ScheduledFuture<?> scheduledRuns;

    public DeadLetterRetryScheduler(DeadLetterReplayer replayer, DeadLetterRetryProperties properties) {
        this.replayer = replayer;
        this.properties = properties;
        this.taskScheduler = new ThreadPoolTaskScheduler();
        this.taskScheduler.setPoolSize(1);
        this.taskScheduler.setThreadNamePrefix("dead-letter-retry-");
        this.taskScheduler.setWaitForTasksToCompleteOnShutdown(true);
        this.taskScheduler.initialize();
    }

    @Override
    public synchronized void start() {
        if (scheduledRuns != null) {
            return;
        }
        scheduledRuns = taskScheduler.scheduleWithFixedDelay(replayer::replayDeadLetters, properties.interval());
        log.info("Dead letter retry started (every {})", properties.interval());
    }

    @Override
    public synchronized void stop() {
        if (scheduledRuns == null) {
            return;
        }
        // false: do not interrupt a run in progress, it ends by itself after its current message.
        scheduledRuns.cancel(false);
        scheduledRuns = null;
        log.info("Dead letter retry stopped");
    }

    @Override
    public synchronized boolean isRunning() {
        return scheduledRuns != null;
    }

    /** Started with the application only when {@code koba-pay.messaging.retry.enabled} is true. */
    @Override
    public boolean isAutoStartup() {
        return properties.enabled();
    }

    @Override
    public void destroy() {
        stop();
        taskScheduler.shutdown();
    }
}
