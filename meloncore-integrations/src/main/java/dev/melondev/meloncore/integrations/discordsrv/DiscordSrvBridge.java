package dev.melondev.meloncore.integrations.discordsrv;

import dev.melondev.meloncore.api.model.AuditEntry;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Optional DiscordSRV audit forwarding bridge using reflection only (zero
 * compile-time DiscordSRV/JDA dependency). Forwards formatted staff audit
 * entries to the configured channel id when DiscordSRV is available; never
 * logs or embeds credentials, and degrades to a silent no-op on any failure.
 */
public final class DiscordSrvBridge {

    private static final String DISCORDSRV_CLASS = "github.scarsz.discordsrv.DiscordSRV";
    private static final int MAX_MESSAGE_LENGTH = 1800;
    private static final int MAX_FIELD_LENGTH = 200;

    private final Logger logger;
    private final String channelId;
    private volatile boolean active;
    private volatile Object discordSrv;
    private volatile Object cachedJda;
    private volatile boolean warned;

    public DiscordSrvBridge(Logger logger, String channelId) {
        this.logger = Objects.requireNonNull(logger, "logger");
        this.channelId = channelId == null ? "" : channelId.trim();
    }

    public boolean enable() {
        if (channelId.isEmpty()) {
            logger.info("[MelonCore/Integrations] DiscordSRV audit-channel is blank; audit forwarding stays disabled.");
            return false;
        }
        try {
            Class<?> type = loadClass(DISCORDSRV_CLASS);
            if (type == null) {
                logger.info("[MelonCore/Integrations] DiscordSRV classes not found; audit forwarding stays disabled.");
                return false;
            }
            Object instance = invokeStaticNoArg(type, "getPlugin");
            if (instance == null) {
                logger.info("[MelonCore/Integrations] DiscordSRV plugin instance not ready; audit forwarding stays disabled.");
                return false;
            }
            this.discordSrv = instance;
            this.active = true;
            return true;
        } catch (Throwable t) {
            logger.info("[MelonCore/Integrations] DiscordSRV bridge unavailable ("
                    + t.getClass().getSimpleName() + "); audit forwarding stays disabled.");
            disable();
            return false;
        }
    }

    public void disable() {
        active = false;
        discordSrv = null;
        cachedJda = null;
        warned = false;
    }

    public boolean isActive() {
        return active;
    }

    /**
     * Audit sink callback. Never throws back into {@code AuditLogService}.
     */
    public void forward(AuditEntry entry) {
        if (!active || entry == null) {
            return;
        }
        try {
            Object jda = resolveJda();
            if (jda == null) {
                return;
            }
            Object textChannel = invokeOneArg(jda, "getTextChannelById", String.class, channelId);
            if (textChannel == null) {
                warnOnce("DiscordSRV channel lookup returned no channel for configured audit-channel");
                return;
            }
            Object action = invokeOneArg(textChannel, "sendMessage", String.class, formatEntry(entry));
            if (action == null) {
                return;
            }
            invokeNoArg(action, "queue");
        } catch (Throwable t) {
            warnOnce("DiscordSRV audit forwarding failed (" + t.getClass().getSimpleName() + ")");
        }
    }

    public static String formatEntry(AuditEntry entry) {
        Objects.requireNonNull(entry, "entry");
        String message = "[" + entry.timestamp() + "] "
                + sanitize(entry.actorName())
                + " | module=" + sanitize(entry.module())
                + " | action=" + sanitize(entry.action())
                + " | target=" + sanitize(entry.target())
                + " | " + sanitize(entry.details());
        return truncate(message, MAX_MESSAGE_LENGTH);
    }

    public static String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        if (maxLength <= 0) {
            return "";
        }
        if (value.length() <= maxLength) {
            return value;
        }
        if (maxLength <= 3) {
            return value.substring(0, maxLength);
        }
        return value.substring(0, maxLength - 3) + "...";
    }

    private static String sanitize(String raw) {
        if (raw == null) {
            return "-";
        }
        String cleaned = raw;
        try {
            cleaned = cleaned.replaceAll("[\\p{Cntrl}]", " ");
        } catch (Throwable ignored) {
            cleaned = cleaned.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        }
        cleaned = cleaned.replace("@everyone", "@ everyone").replace("@here", "@ here").trim();
        if (cleaned.length() > MAX_FIELD_LENGTH) {
            cleaned = cleaned.substring(0, MAX_FIELD_LENGTH) + "...";
        }
        return cleaned.isEmpty() ? "-" : cleaned;
    }

    private Object resolveJda() {
        Object cached = cachedJda;
        if (cached != null) {
            return cached;
        }
        Object plugin = discordSrv;
        if (plugin == null) {
            return null;
        }
        Object jda = invokeNoArg(plugin, "getJda");
        if (jda == null) {
            jda = invokeNoArg(plugin, "getJDA");
        }
        if (jda != null) {
            cachedJda = jda;
        }
        return jda;
    }

    private void warnOnce(String message) {
        if (warned) {
            return;
        }
        warned = true;
        logger.warning("[MelonCore/Integrations] " + message + "; further DiscordSRV errors suppressed.");
    }

    private static Class<?> loadClass(String name) {
        ClassLoader own = DiscordSrvBridge.class.getClassLoader();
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

    private static Object invokeStaticNoArg(Class<?> type, String methodName) throws Exception {
        Method method = findMethod(type, methodName, 0);
        if (method == null || !Modifier.isStatic(method.getModifiers())) {
            return null;
        }
        trySetAccessible(method, null);
        return method.invoke(null);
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

    private static Object invokeOneArg(Object target, String methodName, Class<?> argType, Object arg) throws Exception {
        if (target == null) {
            return null;
        }
        Method candidate = null;
        for (Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(methodName) || method.getParameterCount() != 1) {
                continue;
            }
            Class<?> parameter = method.getParameterTypes()[0];
            if (parameter.isAssignableFrom(argType) || (arg != null && parameter.isInstance(arg))) {
                candidate = method;
                break;
            }
        }
        if (candidate == null) {
            return null;
        }
        trySetAccessible(candidate, target);
        return candidate.invoke(target, arg);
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
