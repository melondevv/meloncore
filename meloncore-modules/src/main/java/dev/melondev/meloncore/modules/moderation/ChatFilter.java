package dev.melondev.meloncore.modules.moderation;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Configurable blocked-word matcher plus per-player anti-spam cooldown tracker.
 * Purely synchronous and thread-safe; all timestamps are supplied by callers for testability.
 */
public final class ChatFilter {

    private final List<String> blockedWords;
    private final List<Pattern> blockedPatterns;
    private final long cooldownMillis;
    private final Map<UUID, Long> lastMessageAt = new ConcurrentHashMap<>();

    public ChatFilter(List<String> blockedWords, long cooldownMillis) {
        this.blockedWords = blockedWords == null ? List.of() : List.copyOf(blockedWords);
        this.blockedPatterns = this.blockedWords.stream()
                .filter(word -> word != null && !word.isBlank())
                .map(String::trim)
                .map(word -> Pattern.compile(
                        "(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])"))
                .toList();
        this.cooldownMillis = Math.max(0L, cooldownMillis);
    }

    public long cooldownMillis() {
        return cooldownMillis;
    }

    public List<String> blockedWords() {
        return blockedWords;
    }

    public Optional<String> findBlockedWord(String message) {
        if (message == null || message.isEmpty() || blockedPatterns.isEmpty()) {
            return Optional.empty();
        }
        for (int i = 0; i < blockedPatterns.size(); i++) {
            if (blockedPatterns.get(i).matcher(message).find()) {
                return Optional.of(blockedWords.get(i));
            }
        }
        return Optional.empty();
    }

    /**
     * Checks whether the player may send another chat message at {@code nowMillis}.
     * When allowed, records the timestamp and returns {@code 0}; otherwise returns the
     * remaining cooldown in milliseconds without extending the window.
     */
    public long checkAndRecord(UUID playerId, long nowMillis) {
        Objects.requireNonNull(playerId, "playerId");
        if (cooldownMillis <= 0L) {
            lastMessageAt.put(playerId, nowMillis);
            return 0L;
        }
        long[] result = {0L};
        lastMessageAt.compute(playerId, (id, previous) -> {
            if (previous != null) {
                long elapsed = Math.max(0L, nowMillis - previous);
                if (elapsed < cooldownMillis) {
                    result[0] = cooldownMillis - elapsed;
                    return previous;
                }
            }
            result[0] = 0L;
            return nowMillis;
        });
        return result[0];
    }

    public void clear(UUID playerId) {
        if (playerId != null) {
            lastMessageAt.remove(playerId);
        }
    }

    public void clearAll() {
        lastMessageAt.clear();
    }

    public int trackedPlayers() {
        return lastMessageAt.size();
    }
}
