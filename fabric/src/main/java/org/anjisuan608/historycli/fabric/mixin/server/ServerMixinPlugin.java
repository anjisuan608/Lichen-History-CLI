package org.anjisuan608.historycli.fabric.mixin.server;

import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.util.List;
import java.util.Set;

/**
 * 跨版本 Mixin 门控插件：
 * MC 26.1 ~ 26.3 的 {@code DedicatedServer#handleConsoleInput} 签名为
 * {@code (String, CommandSourceStack)V}；MC 26.4 / 26.4.1 收敛为 {@code (String)V}。
 * 这里通过 ASM 字节码探测（不触发目标类提前加载），在运行期只启用匹配当前 MC 版本的那个 Mixin，
 * 让同一个 Fabric jar 覆盖 MC 26.1 ~ 26.4.1。
 */
public final class ServerMixinPlugin implements IMixinConfigPlugin {

    private static final String TARGET = "net.minecraft.server.dedicated.DedicatedServer";
    private static final String DESC_NEW = "(Ljava/lang/String;)V";
    private static final String DESC_LEGACY = "(Ljava/lang/String;Lnet/minecraft/commands/CommandSourceStack;)V";

    private Boolean hasSingleArg;

    private boolean isSingleArgHandleConsoleInput() {
        if (hasSingleArg != null) {
            return hasSingleArg;
        }
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(TARGET, false);
            for (MethodNode m : node.methods) {
                if ("handleConsoleInput".equals(m.name)) {
                    if (DESC_NEW.equals(m.desc)) {
                        hasSingleArg = true;
                        return true;
                    }
                    if (DESC_LEGACY.equals(m.desc)) {
                        hasSingleArg = false;
                        return false;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 读取失败时回退为 true（26.4+ 签名），避免阻塞启动
        }
        hasSingleArg = true;
        return true;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".DedicatedServerMixin")) {
            return isSingleArgHandleConsoleInput();
        }
        if (mixinClassName.endsWith(".DedicatedServerLegacyMixin")) {
            return !isSingleArgHandleConsoleInput();
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
