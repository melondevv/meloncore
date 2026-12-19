package dev.melondev.meloncore.core.scheduler;

/**
 * Unified cancellation handle wrapping Paper/Folia ScheduledTask or test handles.
 */
public interface ScheduledHandle {

    void cancel();

    boolean isCancelled();

    ScheduledHandle NOOP = new ScheduledHandle() {
        @Override public void cancel() {}
        @Override public boolean isCancelled() { return true; }
    };
}
