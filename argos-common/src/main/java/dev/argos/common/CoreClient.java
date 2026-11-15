package dev.argos.common;

import com.google.gson.JsonObject;
import dev.argos.protocol.Ack;
import dev.argos.protocol.CloseCodes;
import dev.argos.protocol.Event;
import dev.argos.protocol.EventBatch;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.Hello;
import dev.argos.protocol.Message;
import dev.argos.protocol.MessageCodec;
import dev.argos.protocol.ProtocolException;
import dev.argos.protocol.Push;
import dev.argos.protocol.Request;
import dev.argos.protocol.Response;
import dev.argos.protocol.Welcome;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.Payloads;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Queue;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongConsumer;

/**
 * Keeps the WebSocket connection to the Core alive: delivers events, sends requests and receives pushes.
 *
 * <p>Events are queued in memory and sent in batches. A batch stays in flight until the Core acknowledges it and
 * is sent again after a reconnect. Whatever is still undelivered at shutdown is written to a buffer file and sent
 * after the next start. All connection state lives on one background thread; the public methods are safe to call
 * from any thread. Listeners run on that background thread too and must not block.
 */
public final class CoreClient implements AutoCloseable {

    private static final int MAX_BATCH_SIZE = 500;
    private static final int MAX_IN_FLIGHT_BATCHES = 8;
    private static final int MAX_PENDING_EVENTS = 100_000;
    private static final long FLUSH_INTERVAL_MILLIS = 1_000;
    private static final long PING_INTERVAL_MILLIS = 30_000;
    private static final long MIN_RECONNECT_DELAY_MILLIS = 1_000;
    private static final long MAX_RECONNECT_DELAY_MILLIS = 60_000;
    private static final long REQUEST_TIMEOUT_MILLIS = 10_000;
    private static final long CLOSE_TIMEOUT_MILLIS = 3_000;

    private final CoreConnectionConfig config;
    private final Hello hello;
    private final ArgosLogger logger;
    private final Path bufferFile;
    private final HttpClient http;
    private final ScheduledExecutorService executor;

    private final Queue<Event> pending = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pendingCount = new AtomicInteger();
    private final AtomicLong droppedEvents = new AtomicLong();
    private final Map<String, Consumer<JsonObject>> pushHandlers = new ConcurrentHashMap<>();
    private final List<Consumer<Welcome>> welcomeListeners = new CopyOnWriteArrayList<>();

    // Only touched on the executor thread.
    private final NavigableMap<Long, EventBatch> inFlight = new TreeMap<>();
    /** When each batch in flight was sent, for {@link #onBatchAcknowledged}. */
    private final Map<Long, Long> sentAt = new HashMap<>();
    private volatile LongConsumer ackListener;
    private final Map<Long, CompletableFuture<JsonObject>> pendingRequests = new HashMap<>();
    private long nextSequence = 1;
    private long nextRequestId = 1;
    private WebSocket socket;
    private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);
    private boolean connecting;
    private int failedAttempts;

    private volatile boolean welcomed;
    private volatile boolean closed;
    /** Another server took over this token; see {@link CloseCodes#REPLACED}. */
    private volatile boolean replaced;

    /**
     * @param bufferFile where undelivered events are kept across a restart, or {@code null} to drop them
     */
    public CoreClient(CoreConnectionConfig config, Hello hello, ArgosLogger logger, Path bufferFile) {
        this.config = config;
        this.hello = hello;
        this.logger = logger;
        this.bufferFile = bufferFile;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "argos-core-client");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Called for every push on this topic. Register before {@link #start()}. */
    public void onPush(String topic, Consumer<JsonObject> handler) {
        pushHandlers.put(topic, handler);
    }

    /**
     * Called with the milliseconds from sending a batch of events to the Core's acknowledgement, which comes once
     * the batch is stored. For measurements such as the load test; register before {@link #start()}.
     */
    public void onBatchAcknowledged(LongConsumer listener) {
        this.ackListener = listener;
    }

    /** Events queued and not yet sent to the Core. */
    public int pendingEvents() {
        return pendingCount.get();
    }

    /** Events dropped because the queue was full. */
    public long droppedEvents() {
        return droppedEvents.get();
    }

    /** Called after every successful (re)connect. Register before {@link #start()}. */
    public void onWelcome(Consumer<Welcome> listener) {
        welcomeListeners.add(listener);
    }

    public void start() {
        executor.execute(guarded(this::restoreBuffer));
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

    /**
     * Asks the Core to do something. Fails with a {@link CoreRequestException}: with the Core's error code, or
     * {@link ErrorCodes#UNAVAILABLE} when the Core is not connected or does not answer in time.
     */
    public <T> CompletableFuture<T> request(String action, Object payload, Class<T> resultType) {
        CompletableFuture<JsonObject> response = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                if (!welcomed) {
                    response.completeExceptionally(unavailable());
                    return;
                }
                long id = nextRequestId++;
                pendingRequests.put(id, response);
                transmit(new Request(id, action, Payloads.toJson(payload)));
            });
        } catch (RejectedExecutionException e) {
            response.completeExceptionally(unavailable());
        }
        return response
                .orTimeout(REQUEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .whenComplete((result, error) -> {
                    if (error instanceof TimeoutException) {
                        runOnExecutor(() -> pendingRequests.values().remove(response));
                    }
                })
                .exceptionallyCompose(error -> CompletableFuture.failedFuture(
                        unwrap(error) instanceof CoreRequestException known ? known : unavailable()))
                .thenApply(json -> Payloads.fromJson(json, resultType));
    }

    /** Whether the Core accepted this server and events are being delivered. */
    public boolean isConnected() {
        return welcomed;
    }

    /** Tries to deliver what is still queued, keeps the rest for the next start, then disconnects. */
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
            // Shutting down anyway; what was not delivered goes into the buffer below.
        }
        try {
            executor.submit(guarded(this::saveBuffer)).get(CLOSE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logger.warn("Could not save undelivered events: " + e.getMessage());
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
            case Ack ack -> acknowledged(ack.sequence());
            case Response response -> onResponse(response);
            case Push push -> onPush(push);
            default -> logger.warn("Ignoring unexpected " + message.getClass().getSimpleName()
                    + " from the Argos Core");
        }
    }

    private void acknowledged(long sequence) {
        inFlight.remove(sequence);
        Long sent = sentAt.remove(sequence);
        LongConsumer listener = ackListener;
        if (sent != null && listener != null) {
            listener.accept(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - sent));
        }
    }

    private void onWelcome(Welcome welcome) {
        welcomed = true;
        failedAttempts = 0;
        logger.info("Connected to Argos Core " + welcome.coreVersion() + " as '" + welcome.serverName() + "'");
        for (Consumer<Welcome> listener : welcomeListeners) {
            guarded(() -> listener.accept(welcome)).run();
        }
        inFlight.values().forEach(batch -> {
            sentAt.put(batch.sequence(), System.nanoTime());
            transmit(batch);
        });
        flush();
    }

    private void onResponse(Response response) {
        CompletableFuture<JsonObject> request = pendingRequests.remove(response.id());
        if (request == null) {
            return;
        }
        if (response.isSuccess()) {
            request.complete(response.payload() == null ? new JsonObject() : response.payload());
        } else {
            request.completeExceptionally(new CoreRequestException(response.errorCode(), response.errorMessage()));
        }
    }

    private void onPush(Push push) {
        Consumer<JsonObject> handler = pushHandlers.get(push.topic());
        if (handler != null) {
            guarded(() -> handler.accept(push.payload())).run();
        }
    }

    private void onClosed(WebSocket webSocket, int statusCode, String reason) {
        if (webSocket != socket) {
            return;
        }
        if (statusCode == CloseCodes.REPLACED) {
            // Another server with this token connected. Reconnecting would only push it out in turn.
            replaced = true;
            logger.warn("Another server connected to the Argos Core with this server's token, so this one was "
                    + "disconnected. Give every server its own token; this one does not reconnect until restarted.");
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
        pendingRequests.values().forEach(request -> request.completeExceptionally(unavailable()));
        pendingRequests.clear();
        if (closed || replaced) {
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
            Event large = null;
            Event event;
            while (events.size() < MAX_BATCH_SIZE && (event = pending.poll()) != null) {
                pendingCount.decrementAndGet();
                // A blackbox recording may be megabytes: it travels in a batch of its own.
                if (EventTypes.BLACKBOX.equals(event.type())) {
                    if (events.isEmpty()) {
                        events.add(event);
                    } else {
                        large = event;
                    }
                    break;
                }
                events.add(event);
            }
            if (events.isEmpty()) {
                return;
            }
            sendBatch(events);
            if (large != null) {
                sendBatch(List.of(large));
            }
        }
    }

    private void sendBatch(List<Event> events) {
        EventBatch batch = new EventBatch(nextSequence++, events);
        inFlight.put(batch.sequence(), batch);
        sentAt.put(batch.sequence(), System.nanoTime());
        transmit(batch);
    }

    /** Keeps undelivered events for the next start. Addresses are never written to disk; their hashes are. */
    private void saveBuffer() {
        if (bufferFile == null) {
            return;
        }
        List<Event> unsent = new ArrayList<>();
        inFlight.values().forEach(batch -> unsent.addAll(batch.events()));
        unsent.addAll(pending);
        if (unsent.isEmpty()) {
            return;
        }
        List<Event> withoutAddresses = unsent.stream().map(CoreClient::withoutAddress).toList();
        try {
            Files.createDirectories(bufferFile.toAbsolutePath().getParent());
            Files.writeString(bufferFile, MessageCodec.encode(new EventBatch(0, withoutAddresses)));
            logger.info("Kept " + unsent.size() + " undelivered events for the next start");
        } catch (IOException e) {
            logger.warn("Could not save " + unsent.size() + " undelivered events: " + e.getMessage());
        }
    }

    private void restoreBuffer() {
        if (bufferFile == null || Files.notExists(bufferFile)) {
            return;
        }
        try {
            EventBatch saved = (EventBatch) MessageCodec.decode(Files.readString(bufferFile));
            saved.events().forEach(this::send);
            Files.delete(bufferFile);
            logger.info("Sending " + saved.events().size() + " events left over from the last run");
        } catch (IOException | ProtocolException | ClassCastException e) {
            logger.warn("Ignoring unreadable event buffer " + bufferFile + ": " + e.getMessage());
        }
    }

    private static Event withoutAddress(Event event) {
        if (event.data() == null || !event.data().has("ip")) {
            return event;
        }
        JsonObject data = event.data().deepCopy();
        data.remove("ip");
        return new Event(event.id(), event.type(), event.timestamp(), event.playerId(), event.playerName(), data);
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

    private static CoreRequestException unavailable() {
        return new CoreRequestException(ErrorCodes.UNAVAILABLE, "The Argos Core is not reachable right now");
    }

    private static Throwable unwrap(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
    }

    private static String describe(Throwable error) {
        Throwable cause = unwrap(error);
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
