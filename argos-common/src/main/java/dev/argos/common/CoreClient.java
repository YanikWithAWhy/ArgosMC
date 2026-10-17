package dev.argos.common;

import dev.argos.protocol.Ack;
import dev.argos.protocol.Event;
import dev.argos.protocol.EventBatch;
import dev.argos.protocol.Hello;
import dev.argos.protocol.Message;
import dev.argos.protocol.MessageCodec;
import dev.argos.protocol.ProtocolException;
import dev.argos.protocol.Welcome;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.Queue;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * Keeps the WebSocket connection to the Core alive and delivers events to it.
 *
 * <p>Events are queued in memory and sent in batches. A batch stays in flight until the Core acknowledges it and
 * is sent again after a reconnect, so events survive short outages. All connection state lives on a single
 * background thread; {@link #send(Event)} is safe to call from any thread.
 */
public final class CoreClient implements AutoCloseable {

    private static final int MAX_BATCH_SIZE = 500;
    private static final int MAX_IN_FLIGHT_BATCHES = 8;
    private static final int MAX_PENDING_EVENTS = 100_000;
    private static final long FLUSH_INTERVAL_MILLIS = 1_000;
    private static final long PING_INTERVAL_MILLIS = 30_000;
    private static final long MIN_RECONNECT_DELAY_MILLIS = 1_000;
    private static final long MAX_RECONNECT_DELAY_MILLIS = 60_000;
    private static final long CLOSE_TIMEOUT_MILLIS = 3_000;

    private final CoreConnectionConfig config;
    private final Hello hello;
    private final ArgosLogger logger;
    private final HttpClient http;
    private final ScheduledExecutorService executor;

    private final Queue<Event> pending = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pendingCount = new AtomicInteger();
    private final AtomicLong droppedEvents = new AtomicLong();

    // Only touched on the executor thread.
    private final NavigableMap<Long, EventBatch> inFlight = new TreeMap<>();
    private long nextSequence = 1;
    private WebSocket socket;
    private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);
    private boolean connecting;
    private int failedAttempts;

    private volatile boolean welcomed;
    private volatile boolean closed;

    public CoreClient(CoreConnectionConfig config, Hello hello, ArgosLogger logger) {
        this.config = config;
        this.hello = hello;
        this.logger = logger;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "argos-core-client");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        executor.execute(this::connect);
        executor.scheduleWithFixedDelay(guarded(this::flush), FLUSH_INTERVAL_MILLIS, FLUSH_INTERVAL_MILLIS,
                TimeUnit.MILLISECONDS);
        executor.scheduleWithFixedDelay(guarded(this::ping), PING_INTERVAL_MILLIS, PING_INTERVAL_MILLIS,
                TimeUnit.MILLISECONDS);
    }

    /** Queues an event for delivery. Never blocks; drops the oldest events if the Core is gone for too long. */
    public void send(Event event) {
        if (closed) {
            return;
        }
        pending.add(event);
        if (pendingCount.incrementAndGet() > MAX_PENDING_EVENTS && pending.poll() != null) {
            pendingCount.decrementAndGet();
            if (droppedEvents.getAndIncrement() % 1_000 == 0) {
                logger.warn("Argos Core unreachable for too long, dropping the oldest events ("
                        + droppedEvents.get() + " so far)");
            }
        }
    }

    /** Whether the Core accepted this server and events are being delivered. */
    public boolean isConnected() {
        return welcomed;
    }

    /** Tries to deliver what is still queued, then disconnects. Waits at most a few seconds. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            CompletableFuture.supplyAsync(this::flushAndDisconnect, executor)
                    .thenCompose(Function.identity())
                    .get(CLOSE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // Shutting down anyway; events that did not make it are lost.
        }
        executor.shutdownNow();
        http.shutdownNow();
    }

    private CompletableFuture<Void> flushAndDisconnect() {
        flush();
        WebSocket target = socket;
        if (target == null) {
            return CompletableFuture.completedFuture(null);
        }
        return sendChain
                .thenCompose(ignored -> target.sendClose(WebSocket.NORMAL_CLOSURE, "shutdown"))
                .thenAccept(ignored -> {
                });
    }

    private void connect() {
        if (closed || socket != null || connecting) {
            return;
        }
        connecting = true;
        http.newWebSocketBuilder()
                .header("Authorization", "Bearer " + config.token())
                .connectTimeout(Duration.ofSeconds(10))
                .buildAsync(config.uri(), new Listener())
                .whenCompleteAsync(this::onConnectResult, executor);
    }

    private void onConnectResult(WebSocket webSocket, Throwable error) {
        connecting = false;
        if (error != null) {
            onConnectionLost(describe(error));
            return;
        }
        if (closed) {
            webSocket.abort();
            return;
        }
        socket = webSocket;
        sendChain = CompletableFuture.completedFuture(null);
        transmit(hello);
    }

    private void onMessage(WebSocket webSocket, String text) {
        if (webSocket != socket) {
            return;
        }
        Message message;
        try {
            message = MessageCodec.decode(text);
        } catch (ProtocolException e) {
            logger.warn("Ignoring invalid message from the Argos Core: " + e.getMessage());
            return;
        }
        switch (message) {
            case Welcome welcome -> onWelcome(welcome);
            case Ack ack -> inFlight.remove(ack.sequence());
            default -> logger.warn("Ignoring unexpected " + message.getClass().getSimpleName()
                    + " from the Argos Core");
        }
    }

    private void onWelcome(Welcome welcome) {
        welcomed = true;
        failedAttempts = 0;
        logger.info("Connected to Argos Core " + welcome.coreVersion() + " as '" + welcome.serverName() + "'");
        inFlight.values().forEach(this::transmit);
        flush();
    }

    private void onClosed(WebSocket webSocket, int statusCode, String reason) {
        if (webSocket != socket) {
            return;
        }
        onConnectionLost("closed by the Core (" + statusCode + (reason.isEmpty() ? "" : ": " + reason) + ")");
    }

    private void onConnectionLost(String reason) {
        boolean wasWelcomed = welcomed;
        welcomed = false;
        if (socket != null) {
            socket.abort();
            socket = null;
        }
        if (closed) {
            return;
        }
        long delay = Math.min(MAX_RECONNECT_DELAY_MILLIS, MIN_RECONNECT_DELAY_MILLIS << Math.min(failedAttempts, 6));
        delay += ThreadLocalRandom.current().nextLong(delay / 4 + 1);
        failedAttempts++;
        if (wasWelcomed || failedAttempts == 1 || failedAttempts % 10 == 0) {
            logger.warn("No connection to the Argos Core: " + reason + ". Retrying in " + (delay / 1000) + "s"
                    + (failedAttempts > 1 ? " (attempt " + failedAttempts + ")" : ""));
        }
        executor.schedule(this::connect, delay, TimeUnit.MILLISECONDS);
    }

    private void flush() {
        if (!welcomed) {
            return;
        }
        while (inFlight.size() < MAX_IN_FLIGHT_BATCHES && !pending.isEmpty()) {
            List<Event> events = new ArrayList<>(Math.min(MAX_BATCH_SIZE, Math.max(pendingCount.get(), 1)));
            Event event;
            while (events.size() < MAX_BATCH_SIZE && (event = pending.poll()) != null) {
                pendingCount.decrementAndGet();
                events.add(event);
            }
            if (events.isEmpty()) {
                return;
            }
            EventBatch batch = new EventBatch(nextSequence++, events);
            inFlight.put(batch.sequence(), batch);
            transmit(batch);
        }
    }

    private void ping() {
        if (welcomed) {
            enqueueSend(target -> target.sendPing(ByteBuffer.allocate(0)));
        }
    }

    private void transmit(Message message) {
        String text = MessageCodec.encode(message);
        enqueueSend(target -> target.sendText(text, true));
    }

    /** The JDK WebSocket allows one outstanding send at a time, so sends are chained. */
    private void enqueueSend(Function<WebSocket, CompletableFuture<WebSocket>> send) {
        WebSocket target = socket;
        if (target == null) {
            return;
        }
        sendChain = sendChain
                .thenCompose(ignored -> send.apply(target))
                .whenCompleteAsync((ignored, error) -> {
                    if (error != null && target == socket) {
                        onConnectionLost(describe(error));
                    }
                }, executor);
    }

    private void runOnExecutor(Runnable task) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException e) {
            // Closed in the meantime.
        }
    }

    private Runnable guarded(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                logger.error("Unexpected error in the Argos Core connection", e);
            }
        };
    }

    private static String describe(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof WebSocketHandshakeException handshake) {
            int status = handshake.getResponse().statusCode();
            if (status == 401) {
                return "the Core rejected the token (HTTP 401), check core.token";
            }
            return "handshake failed (HTTP " + status + ")";
        }
        String message = cause.getMessage();
        return cause.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    private final class Listener implements WebSocket.Listener {

        private final StringBuilder buffer = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String text = buffer.toString();
                buffer.setLength(0);
                runOnExecutor(() -> onMessage(webSocket, text));
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            runOnExecutor(() -> onClosed(webSocket, statusCode, reason));
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            runOnExecutor(() -> {
                if (webSocket == socket) {
                    onConnectionLost(describe(error));
                }
            });
        }
    }
}
