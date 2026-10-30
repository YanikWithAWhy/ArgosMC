package dev.argos.core.panoptes;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Keeps the word lists with a link up to date: fetched once after the start and then once a day. A list that fails
 * to load keeps its last copy and shows the error in the Console.
 */
@Service
public class WordListFetcher {

    private static final Logger log = LoggerFactory.getLogger(WordListFetcher.class);
    static final Duration REFRESH = Duration.ofDays(1);
    /** Word lists are small; anything larger is not one. */
    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_WORDS = 50_000;
    static final int MAX_WORD_LENGTH = 100;

    private final PanoptesStore store;
    private final RulesPublisher publisher;
    private final boolean enabled;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    WordListFetcher(PanoptesStore store, RulesPublisher publisher,
            @Value("${argos.core.panoptes.fetch-lists:true}") boolean enabled) {
        this.store = store;
        this.publisher = publisher;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    void afterStart() {
        Thread.ofVirtual().name("argos-word-lists").start(this::refreshDue);
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 3_600_000)
    void hourly() {
        refreshDue();
    }

    void refreshDue() {
        if (!enabled) {
            return;
        }
        boolean changed = false;
        for (PanoptesStore.WordList list : store.due(Instant.now().minus(REFRESH))) {
            changed |= refresh(list);
        }
        if (changed) {
            publisher.publish();
        }
    }

    /** @return whether the words changed */
    public boolean refresh(PanoptesStore.WordList list) {
        try {
            List<String> words = fetch(list.url());
            store.setWords(list.id(), words);
            return !words.equals(list.words());
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Could not load the word list {} from {}: {}", list.name(), list.url(), e.getMessage());
            store.setError(list.id(), e.getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    List<String> fetch(String url) throws IOException, InterruptedException {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("Only https links can be loaded");
        }
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).GET().build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw new IOException("The server answered " + response.statusCode());
            }
            byte[] bytes = body.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new IOException("The list is larger than " + MAX_BYTES / 1024 / 1024 + " MB");
            }
            return parse(new String(bytes, StandardCharsets.UTF_8));
        }
    }

    /**
     * One word or phrase per line; empty lines and lines starting with # are left out, as are lines too long to be a
     * word. Also takes a JSON array of strings.
     */
    public static List<String> parse(String text) {
        String trimmed = text.strip();
        Set<String> words = new LinkedHashSet<>();
        if (trimmed.startsWith("[")) {
            for (var element : com.google.gson.JsonParser.parseString(trimmed).getAsJsonArray()) {
                if (element.isJsonPrimitive()) {
                    add(words, element.getAsString());
                }
            }
        } else {
            for (String line : trimmed.split("\\R")) {
                if (!line.startsWith("#")) {
                    add(words, line);
                }
            }
        }
        if (words.size() > MAX_WORDS) {
            throw new IllegalArgumentException("The list has more than " + MAX_WORDS + " words");
        }
        return List.copyOf(words);
    }

    private static void add(Set<String> words, String word) {
        String clean = word.strip();
        if (!clean.isEmpty() && clean.length() <= MAX_WORD_LENGTH) {
            words.add(clean);
        }
    }
}
