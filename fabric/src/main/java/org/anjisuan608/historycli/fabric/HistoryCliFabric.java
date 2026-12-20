package org.anjisuan608.historycli.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import org.anjisuan608.historycli.HistoryCliConfigIO;
import org.anjisuan608.historycli.HistoryStore;
import org.anjisuan608.historycli.fabric.server.ServerHistoryCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

public final class HistoryCliFabric implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("lichenhistorycli");

    public static HistoryStore serverStore;
    public static boolean enableIntegratedHistory = false;

    /** 服务端配置（[server] 节），启动读取、reload 时重新读取。 */
    public static boolean serverRecordEnabled = true;
    public static int serverHistorySize = 500;

    @Override
    public void onInitialize() {
        readConfig();
        CustomSuggestionCompat.install();
        CommandRegistrationCallback.EVENT.register(ServerHistoryCommand::register);

        if (FabricLoader.getInstance().getEnvironmentType() == net.fabricmc.api.EnvType.SERVER) {
            Path file = FabricLoader.getInstance().getGameDir().resolve("local/historycli/command_history.log");
            serverStore = new HistoryStore(file);
            applyServerConfig();
            try {
                serverStore.read();
            } catch (Exception e) {
                // 日志损坏时用空历史继续，而不是让 mod 起不来
                LOGGER.warn("Failed to read server history, starting empty", e);
            }
            LOGGER.info("Lichen History CLI (Fabric server) loaded, history at {}", file);
        }

        ServerLifecycleEvents.SERVER_STARTED.register(HistoryCliFabric::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(HistoryCliFabric::onServerStopping);
    }

    private static void onServerStopping(MinecraftServer server) {
        if (serverStore != null) {
            // 停服落盘绝不能让异常打断停服序列：磁盘满/只读时 write() 会抛 UncheckedIOException
            try {
                serverStore.write();
                LOGGER.info("Lichen History CLI (Fabric server) history saved");
            } catch (Throwable t) {
                LOGGER.error("Failed to save server history on shutdown", t);
            }
        }
    }

    /** 读取配置文件到内存（不应用到存储）。 */
    private static com.google.gson.JsonObject readConfigFile() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("lichen-history-cli.json");
        return HistoryCliConfigIO.loadOrCreate(file);
    }

    private static void readConfig() {
        applyConfig(readConfigFile());
    }

    private static void applyConfig(com.google.gson.JsonObject root) {
        boolean previousIntegrated = enableIntegratedHistory;
        enableIntegratedHistory = HistoryCliConfigIO.getBool(root, null, "enable_integrated_history", false);
        serverRecordEnabled = HistoryCliConfigIO.getBool(root, "server", "record_history", true);
        serverHistorySize = HistoryCliConfigIO.getInt(root, "server", "history_size", 500);
        applyServerConfig();
        if (previousIntegrated != enableIntegratedHistory) {
            LOGGER.info("enable_integrated_history changed; the command tree is registered at startup, restart to apply");
        }
    }

    private static void applyServerConfig() {
        if (serverStore != null) {
            serverStore.setRecordEnabled(serverRecordEnabled);
            serverStore.setMaxSize(serverHistorySize);
        }
    }

    /**
     * 供 {@code /historycliserver reload} 调用：重新读取配置并应用到历史存储。
     *
     * @return true=已重载；false=配置文件损坏（此时保留当前设置，而不是回落成默认值还报成功）
     */
    public static boolean reloadConfig() {
        com.google.gson.JsonObject root = readConfigFile();
        if (root.entrySet().isEmpty()) {
            LOGGER.warn("lichen-history-cli.json could not be parsed, keeping current settings");
            return false;
        }
        applyConfig(root);
        return true;
    }

    private static void onServerStarted(MinecraftServer server) {
        // 集成服务器（单人/局域网）
        if (!server.isSingleplayer()) {
            return;   // 专用服务器的 store 在 onInitialize 已建好
        }
        // 换存档 / 关掉集成历史：先把旧 store 写盘并丢弃，
        // 否则 serverStore 仍指向世界 A 的文件，世界 B 的命令会一路写进世界 A 的日志
        dropStaleServerStore();
        if (!enableIntegratedHistory) {
            return;
        }
        try {
            Path worldData = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                    .resolve("data").resolve("lichenhistorycli");
            worldData.toFile().mkdirs();
            HistoryStore store = new HistoryStore(worldData.resolve("command_history.log"));
            serverStore = store;
            applyServerConfig();
            store.read();
            LOGGER.info("Lichen History CLI (integrated server) history at {}",
                    worldData.resolve("command_history.log"));
        } catch (Exception e) {
            LOGGER.warn("Failed to init integrated history", e);
        }
    }

    /** 写盘并丢弃当前的集成服务器 store（换存档/关闭集成历史时调用）。 */
    private static void dropStaleServerStore() {
        if (serverStore == null) {
            return;
        }
        try {
            serverStore.write();
        } catch (Exception e) {
            LOGGER.warn("Failed to flush previous integrated history", e);
        }
        serverStore = null;
    }
}
