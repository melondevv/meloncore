package dev.melondev.meloncore.core.module;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Type-safe internal & API service locator preventing circular module dependencies.
 */
public class ServiceRegistry {

    private final Map<Class<?>, Object> services = new ConcurrentHashMap<>();

    public <T> void register(Class<T> type, T implementation) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(implementation, "implementation");
        services.put(type, implementation);
    }

    public <T> void unregister(Class<T> type) {
        services.remove(type);
    }

    public <T> Optional<T> find(Class<T> type) {
        Object instance = services.get(type);
        if (instance == null) {
            return Optional.empty();
        }
        return Optional.of(type.cast(instance));
    }

    public <T> T require(Class<T> type) {
        return find(type).orElseThrow(() -> new IllegalStateException("Required service not registered: " + type.getName()));
    }

    public void clear() {
        services.clear();
    }
}
