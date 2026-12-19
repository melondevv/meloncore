package dev.melondev.meloncore.integrations.protocollib;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;

/**
 * Optional ProtocolLib bridge using clean reflective detection only, keeping
 * ProtocolLib a 100% optional dependency. Logs clearly whether active or
 * absent, exposes {@link ProtocolLibStatus} via integration wiring, and
 * unregisters any tracked packet listeners cleanly on shutdown.
 */
public final class ProtocolLibBridge {

    private static final String PROTOCOL_LIBRARY_CLASS = "com.comphenix.protocol.ProtocolLibrary";

    private final Logger logger;
    private final List<Object> trackedListeners = new CopyOnWriteArrayList<>();
    private volatile boolean active;
    private volatile String version = "not-installed";

    public ProtocolLibBridge(Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    public ProtocolLibStatus enable() {
        try {
            Class<?> type = loadClass(PROTOCOL_LIBRARY_CLASS);
            if (type == null) {
                this.active = false;
                this.version = "not-installed";
                logger.info("[MelonCore/Integrations] ProtocolLib not detected; reflective bridge inactive.");
                return new ProtocolLibStatus(false, version);
            }
            Object plugin = invokeStaticNoArg(type, "getPlugin");
            if (plugin == null) {
                this.active = false;
                this.version = "not-installed";
                logger.info("[MelonCore/Integrations] ProtocolLib classes present but plugin instance unavailable; reflective bridge inactive.");
                return new ProtocolLibStatus(false, version);
            }
            String detected = detectVersion(plugin);
            this.version = detected;
            this.active = true;
            logger.info("[MelonCore/Integrations] ProtocolLib detected (version=" + detected
                    + "); reflective bridge active.");
            return new ProtocolLibStatus(true, detected);
        } catch (Throwable t) {
            disable();
            this.version = "not-installed";
            logger.info("[MelonCore/Integrations] ProtocolLib not available ("
                    + t.getClass().getSimpleName() + "); reflective bridge inactive.");
            return new ProtocolLibStatus(false, version);
        }
    }

    public boolean isActive() {
        return active;
    }

    public String detectedVersion() {
        return version;
    }

    /**
     * Tracks a ProtocolLib packet listener so it can be removed on shutdown.
     */
    public void trackListener(Object listener) {
        if (listener != null && active) {
            trackedListeners.add(listener);
        }
    }

    public void disable() {
        boolean wasActive = active;
        active = false;
        int removed = 0;
        if (wasActive && !trackedListeners.isEmpty()) {
            try {
                Class<?> type = loadClass(PROTOCOL_LIBRARY_CLASS);
                Object protocolManager = type == null ? null : invokeStaticNoArg(type, "getProtocolManager");
                if (protocolManager != null) {
                    Method remove = findMethod(protocolManager.getClass(), "removePacketListener", 1);
                    if (remove != null) {
                        for (Object listener : trackedListeners) {
                            try {
                                trySetAccessible(remove, protocolManager);
                                remove.invoke(protocolManager, listener);
                                removed++;
                            } catch (Throwable ignored) {
                                // Continue removing remaining listeners.
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
                // Degrade silently during shutdown.
            }
        }
        trackedListeners.clear();
        if (wasActive) {
            logger.info("[MelonCore/Integrations] ProtocolLib bridge deactivated; unregistered "
                    + removed + " listener(s).");
        }
    }

    private static String detectVersion(Object plugin) {
        String nested = readNestedVersion(plugin, "getPluginMeta");
        if (nested != null) {
            return nested;
        }
        nested = readNestedVersion(plugin, "getDescription");
        if (nested != null) {
            return nested;
        }
        Object direct = invokeNoArg(plugin, "getVersion");
        if (direct instanceof String value && !value.isBlank()) {
            return value;
        }
        return "unknown";
    }

    private static String readNestedVersion(Object plugin, String containerMethod) {
        try {
            Object container = invokeNoArg(plugin, containerMethod);
            if (container == null) {
                return null;
            }
            Object value = invokeNoArg(container, "getVersion");
            if (value instanceof String text && !text.isBlank()) {
                return text;
            }
        } catch (Throwable ignored) {
            // Try next version lookup strategy.
        }
        return null;
    }

    private static Class<?> loadClass(String name) {
        ClassLoader own = ProtocolLibBridge.class.getClassLoader();
        try {
            return Class.forName(name, false, own);
        } catch (Throwable ignored) {
            // Try context classloader next.
        }
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        if (context != null && context != own) {
            try {
                return Class.forName(name, false, context);
            } catch (Throwable ignored) {
                // Not available.
            }
        }
        return null;
    }

    private static Object invokeStaticNoArg(Class<?> type, String methodName) {
        try {
            Method method = findMethod(type, methodName, 0);
            if (method == null || !Modifier.isStatic(method.getModifiers())) {
                return null;
            }
            trySetAccessible(method, null);
            return method.invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object invokeNoArg(Object target, String methodName) {
        if (target == null) {
            return null;
        }
        try {
            Method method = findMethod(target.getClass(), methodName, 0);
            if (method == null) {
                return null;
            }
            trySetAccessible(method, target);
            return method.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method findMethod(Class<?> type, String methodName, int parameterCount) {
        for (Method method : type.getMethods()) {
            if (method.getName().equals(methodName) && method.getParameterCount() == parameterCount) {
                return method;
            }
        }
        return null;
    }

    private static void trySetAccessible(Method method, Object target) {
        try {
            if (target == null ? !method.canAccess(null) : !method.canAccess(target)) {
                method.trySetAccessible();
            }
        } catch (Throwable ignored) {
            // Proceed with invocation; failure is caught by callers.
        }
    }
}
