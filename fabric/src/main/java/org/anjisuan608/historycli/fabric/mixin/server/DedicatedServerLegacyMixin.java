package org.anjisuan608.historycli.fabric.mixin.server;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.dedicated.DedicatedServer;
import org.anjisuan608.historycli.HistoryCommandHandler;
import org.anjisuan608.historycli.HistoryStore;
import org.anjisuan608.historycli.fabric.HistoryCliFabric;
import org.anjisuan608.historycli.fabric.server.ServerHistoryExpander;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Method;

/**
 * MC 26.1 ~ 26.3 兼容 Mixin：拦截两参版 {@code DedicatedServer#handleConsoleInput(String, CommandSourceStack)}。
 * 由 {@link ServerMixinPlugin} 仅在旧版签名存在时启用。
 */
@Mixin(DedicatedServer.class)
public abstract class DedicatedServerLegacyMixin {

    private static volatile Method legacyHandleConsoleInput;

    private static Method resolveLegacyMethod(Class<?> cls) throws NoSuchMethodException {
        Method m = legacyHandleConsoleInput;
        if (m == null) {
            m = cls.getMethod("handleConsoleInput", String.class, CommandSourceStack.class);
            legacyHandleConsoleInput = m;
        }
        return m;
    }

    @Inject(method = "handleConsoleInput(Ljava/lang/String;Lnet/minecraft/commands/CommandSourceStack;)V",
            at = @At("HEAD"), cancellable = true)
    private void historycli$expandLegacy(String msg, CommandSourceStack source, CallbackInfo ci) {
        if (msg == null || msg.isEmpty()) {
            return;
        }
        String bare = HistoryCommandHandler.stripLeadingSlash(msg);
        if (!bare.startsWith("!")) {
            HistoryStore store = HistoryCliFabric.serverStore;
            if (store != null) {
                store.add(bare);
            }
            return;
        }
        String expanded = ServerHistoryExpander.expand(bare);
        if (expanded == null) {
            HistoryCliFabric.LOGGER.warn("No matching history entry for '{}'", msg);
            ci.cancel();
            return;
        }
        if (expanded.startsWith("!")) {
            HistoryCliFabric.LOGGER.warn("Refusing to expand '{}' to '{}': looks like a bang expression",
                    msg, expanded);
            ci.cancel();
            return;
        }
        try {
            resolveLegacyMethod(this.getClass()).invoke(this, expanded, source);
        } catch (Throwable t) {
            HistoryCliFabric.LOGGER.error("Failed to dispatch expanded console command '{}'", expanded, t);
        }
        ci.cancel();
    }
}
