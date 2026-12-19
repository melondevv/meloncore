package dev.melondev.meloncore.core.wizard;

import dev.melondev.meloncore.core.scheduler.PlatformScheduler;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Optional, opt-in asynchronous GitHub release checker (disabled by default in config).
 * Never blocks server threads and transmits zero player or server PII.
 */
public class UpdateChecker {

    private static final URI RELEASES_API = URI.create("https://api.github.com/repos/melondevv/meloncore/releases/latest");
    private static final Pattern TAG_PATTERN = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"");

    private final String currentVersion;
    private final PlatformScheduler scheduler;
    private final Logger logger;
    private final AtomicReference<String> latestVersion = new AtomicReference<>();

    public UpdateChecker(String currentVersion, PlatformScheduler scheduler, Logger logger) {
        this.currentVersion = Objects.requireNonNull(currentVersion, "currentVersion");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public void checkAsyncIfEnabled(boolean enabled) {
        if (!enabled) {
            return;
        }
        scheduler.runAsync(() -> {
            try {
                HttpClient client = HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(4))
                        .build();
                HttpRequest req = HttpRequest.newBuilder(RELEASES_API)
                        .timeout(Duration.ofSeconds(5))
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "MelonCore/" + currentVersion)
                        .GET()
                        .build();
                HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 200) {
                    Matcher m = TAG_PATTERN.matcher(resp.body());
                    if (m.find()) {
                        String tag = m.group(1).replaceFirst("^v", "");
                        latestVersion.set(tag);
                        if (!tag.equalsIgnoreCase(currentVersion)) {
                            logger.info("[MelonCore/Updates] A newer MelonCore release is available: " + tag
                                    + " (running " + currentVersion + ").");
                        }
                    }
                }
            } catch (Exception ex) {
                logger.fine("[MelonCore/Updates] Skipping update check: " + ex.getMessage());
            }
        });
    }

    public Optional<String> latestVersion() {
        return Optional.ofNullable(latestVersion.get());
    }
}
