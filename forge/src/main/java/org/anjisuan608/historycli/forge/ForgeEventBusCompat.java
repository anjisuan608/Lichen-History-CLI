package org.anjisuan608.historycli.forge;

import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Forge 跨版本事件总线兼容工具（覆盖 Forge 62 ~ 68 / MC 26.1 ~ 26.4.1）。
 *
 * <p>Forge 67/68（MC 26.4+）移除了 {@code MinecraftForge.EVENT_BUS}，改为各事件类的静态 {@code BUS} 字段；
 * Forge 62~66（MC 26.1~26.3）使用 {@code MinecraftForge.EVENT_BUS.addListener(...)}。
 * 这里统一通过反射选择当前运行环境的注册入口，且不引用任何客户端类型。</p>
 */
public final class ForgeEventBusCompat {

    private ForgeEventBusCompat() {
    }

    public static <T> void addListener(Class<T> eventClass, Consumer<T> listener) {
        Object bus = findPerEventBus(eventClass);
        if (bus != null) {
            invokeAddListener(bus, Consumer.class, listener);
            return;
        }
        Object legacyBus = findLegacyEventBus();
        if (legacyBus != null) {
            invokeAddListener(legacyBus, Consumer.class, listener);
            return;
        }
        throw new IllegalStateException("No compatible Forge event bus found for " + eventClass.getName());
    }

    public static <T> void addCancellableListener(Class<T> eventClass, Predicate<T> listener) {
        Object bus = findPerEventBus(eventClass);
        if (bus != null) {
            try {
                Method m = bus.getClass().getMethod("addListener", Predicate.class);
                m.invoke(bus, listener);
                return;
            } catch (ReflectiveOperationException ignored) {
                // Fall back to Consumer
            }
            invokeAddListener(bus, Consumer.class, (Consumer<T>) listener::test);
            return;
        }
        Object legacyBus = findLegacyEventBus();
        if (legacyBus != null) {
            invokeAddListener(legacyBus, Consumer.class, (Consumer<T>) listener::test);
            return;
        }
        throw new IllegalStateException("No compatible Forge event bus found for " + eventClass.getName());
    }

    private static Object findPerEventBus(Class<?> eventClass) {
        try {
            return eventClass.getField("BUS").get(null);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static Object findLegacyEventBus() {
        try {
            Class<?> mf = Class.forName("net.minecraftforge.common.MinecraftForge");
            return mf.getField("EVENT_BUS").get(null);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static void invokeAddListener(Object bus, Class<?> paramType, Object listener) {
        try {
            Method m = bus.getClass().getMethod("addListener", paramType);
            m.invoke(bus, listener);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to register listener on " + bus.getClass().getName(), e);
        }
    }
}
