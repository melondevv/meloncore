package dev.melondev.meloncore.core.module;

import dev.melondev.meloncore.api.module.ModuleState;
import dev.melondev.meloncore.core.audit.AuditLogService;
import dev.melondev.meloncore.core.command.CommandRegistry;
import dev.melondev.meloncore.core.command.CooldownTracker;
import dev.melondev.meloncore.core.config.ConfigManager;
import dev.melondev.meloncore.core.config.ValidationResult;
import dev.melondev.meloncore.core.gui.GuiEngine;
import dev.melondev.meloncore.core.message.MessageService;
import dev.melondev.meloncore.core.permission.PermissionService;
import dev.melondev.meloncore.core.scheduler.PlatformScheduler;
import dev.melondev.meloncore.core.scheduler.ScheduledHandle;
import dev.melondev.meloncore.core.storage.BackupManager;
import dev.melondev.meloncore.core.storage.MigrationRegistry;
import dev.melondev.meloncore.core.storage.PlayerDataRepository;
import dev.melondev.meloncore.core.storage.YamlFileStore;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModuleLifecycleTest {

    @Test
    void moduleManagerEnablesDisablesAndCancelsTrackedTasks(@TempDir Path tempDir) throws Exception {
        Logger log = Logger.getLogger("test");
        BackupManager backups = new BackupManager(tempDir, log, 5);
        MigrationRegistry migrations = new MigrationRegistry(backups, tempDir.resolve("logs"), log);
        try (YamlFileStore store = new YamlFileStore(log);
             AuditLogService audit = new AuditLogService(tempDir.resolve("logs"), log)) {

            ConfigManager cm = new ConfigManager(tempDir, store, migrations, n -> null, log);
            PlayerDataRepository players = new PlayerDataRepository(tempDir.resolve("players"), store, migrations, 64);
            PlatformScheduler scheduler = mock(PlatformScheduler.class);
            MessageService messages = mock(MessageService.class);
            PermissionService perms = new PermissionService();
            CooldownTracker cooldowns = new CooldownTracker();
            CommandRegistry commands = mock(CommandRegistry.class);
            GuiEngine gui = mock(GuiEngine.class);
            ServiceRegistry services = new ServiceRegistry();

            ModuleManager mm = new ModuleManager(cm, id -> new ModuleContext(
                    id, null, tempDir, scheduler, store, players, backups, migrations,
                    cm, messages, perms, commands, cooldowns, gui, audit, services, log), log);

            AtomicBoolean taskCancelled = new AtomicBoolean(false);
            AtomicBoolean disabledCalled = new AtomicBoolean(false);

            mm.register(new MelonModule() {
                @Override public String id() { return "sample"; }
                @Override public String displayName() { return "Sample"; }
                @Override public String description() { return "Test module"; }
                @Override public void onEnable(ModuleContext ctx) {
                    ctx.track(new ScheduledHandle() {
                        @Override public void cancel() { taskCancelled.set(true); }
                        @Override public boolean isCancelled() { return taskCancelled.get(); }
                    });
                }
                @Override public void onDisable() { disabledCalled.set(true); }
                @Override public ValidationResult validateConfig(YamlConfiguration candidate) {
                    return ValidationResult.ok();
                }
            });

            cm.loadInitial(Set.of("sample"));
            mm.enableAll();
            assertEquals(ModuleState.ENABLED, mm.info("sample").orElseThrow().state());

            mm.disableAll();
            assertTrue(disabledCalled.get());
            assertTrue(taskCancelled.get(), "Owned module tasks must be automatically cancelled on disable");
            assertEquals(ModuleState.DISABLED, mm.info("sample").orElseThrow().state());
        }
    }
}
