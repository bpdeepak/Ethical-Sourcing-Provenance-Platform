package com.ethicalsource.notification.stream;

import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** Ends every stream before the web server starts waiting for open requests. */
@Component
class StreamLifecycle implements SmartLifecycle {

    private final StreamRegistry registry;
    private final NotificationSignal signal;
    private volatile boolean running;

    StreamLifecycle(StreamRegistry registry, NotificationSignal signal) {
        this.registry = registry;
        this.signal = signal;
    }

    @Override
    public void start() {
        registry.reopen();
        signal.start();
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        registry.closeAll();
        signal.stop();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        // Higher phases stop first
        return WebServerApplicationContext.GRACEFUL_SHUTDOWN_PHASE + 1;
    }
}
