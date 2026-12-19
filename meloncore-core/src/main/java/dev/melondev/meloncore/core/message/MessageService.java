package dev.melondev.meloncore.core.message;

import dev.melondev.meloncore.core.storage.YamlFileStore;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Customizable English MiniMessage localization engine backed by {@code messages.yml}
 * with bundled JAR default fallback.
 */
public class MessageService {

    private final Path messagesPath;
    private final YamlFileStore fileStore;
    private final Function<String, InputStream> resourceLookup;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private volatile YamlConfiguration messages = new YamlConfiguration();
    private volatile YamlConfiguration defaults = new YamlConfiguration();

    public MessageService(Path dataRoot, YamlFileStore fileStore, Function<String, InputStream> resourceLookup) {
        this.messagesPath = Objects.requireNonNull(dataRoot, "dataRoot").resolve("messages.yml");
        this.fileStore = Objects.requireNonNull(fileStore, "fileStore");
        this.resourceLookup = Objects.requireNonNull(resourceLookup, "resourceLookup");
    }

    public void load() throws IOException {
        try (InputStream is = resourceLookup.apply("messages.yml")) {
            if (is != null) {
                byte[] bytes = is.readAllBytes();
                this.defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(new java.io.ByteArrayInputStream(bytes), StandardCharsets.UTF_8));
                if (!Files.exists(messagesPath)) {
                    if (messagesPath.getParent() != null) {
                        Files.createDirectories(messagesPath.getParent());
                    }
                    Files.write(messagesPath, bytes);
                }
            }
        }
        this.messages = fileStore.loadSafe(messagesPath);
    }

    public String raw(String key, String fallback) {
        String val = messages.getString(key);
        if (val != null) {
            return val;
        }
        String def = defaults.getString(key);
        return def != null ? def : fallback;
    }

    public String prefix() {
        return raw("prefix", ThemeTokens.DEFAULT_PREFIX);
    }

    public Component parse(String miniMessageText, Map<String, String> placeholders) {
        String resolved = miniMessageText.replace("<prefix>", prefix());
        TagResolver.Builder builder = TagResolver.builder();
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                builder.resolver(Placeholder.unparsed(entry.getKey(), entry.getValue() == null ? "" : entry.getValue()));
            }
        }
        return miniMessage.deserialize(resolved, builder.build())
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public Component parse(String miniMessageText) {
        return parse(miniMessageText, Map.of());
    }

    public Component get(String key, Map<String, String> placeholders) {
        String template = raw(key, "<prefix><#E5E7EB>" + key);
        return parse(template, placeholders);
    }

    public Component get(String key) {
        return get(key, Map.of());
    }

    public void send(Audience audience, String key, Map<String, String> placeholders) {
        if (audience == null) {
            return;
        }
        audience.sendMessage(get(key, placeholders));
    }

    public void send(Audience audience, String key) {
        send(audience, key, Map.of());
    }

    public void sendRaw(Audience audience, String miniMessageText, Map<String, String> placeholders) {
        if (audience == null) {
            return;
        }
        audience.sendMessage(parse(miniMessageText, placeholders));
    }
}
