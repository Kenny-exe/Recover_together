package com.recovertogether.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.Executor;

/**
 * Defers best-effort external side-effects (FCM push, SSE fan-out, SMTP email)
 * until after the enclosing database transaction commits, and runs them off the
 * request thread when async dispatch is enabled.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li>Rolled-back transactions never emit ghost pushes, SSE events, or emails.</li>
 *   <li>PostgreSQL connections are released before external network I/O starts.</li>
 *   <li>Failures inside side-effects are logged and swallowed so they never break workflows.</li>
 * </ul>
 */
@Service
public class AfterCommitDispatcher {

    private static final Logger log = LoggerFactory.getLogger(AfterCommitDispatcher.class);

    private final Executor asyncExecutor;
    private final boolean asyncEnabled;

    @Autowired
    public AfterCommitDispatcher(
            @Qualifier("sideEffectTaskExecutor") Executor asyncExecutor,
            @Value("${app.async-dispatch.enabled:true}") boolean asyncEnabled) {
        this.asyncExecutor = asyncExecutor;
        this.asyncEnabled = asyncEnabled;
    }

    /** Direct synchronous dispatcher for unit tests without a Spring context. */
    public static AfterCommitDispatcher direct() {
        return new AfterCommitDispatcher(Runnable::run, false);
    }

    public void runAfterCommit(Runnable task) {
        if (task == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch(task);
                }
            });
        } else {
            dispatch(task);
        }
    }

    private void dispatch(Runnable task) {
        Runnable safeTask = () -> {
            try {
                task.run();
            } catch (Exception e) {
                log.warn("Post-commit side-effect failed: {}", e.getMessage());
            }
        };

        if (asyncEnabled && asyncExecutor != null) {
            asyncExecutor.execute(safeTask);
        } else {
            safeTask.run();
        }
    }
}
