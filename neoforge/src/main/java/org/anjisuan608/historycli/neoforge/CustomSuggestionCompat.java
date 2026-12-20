package org.anjisuan608.historycli.neoforge;

import org.anjisuan608.historycli.HistorySuggestions;

/**
 * 仅在 MC 26.4+（存在 {@code CustomSuggestion}）时安装原生补全包装工厂，
 * 避免在 MC 26.1~26.3 上触发 {@code NoClassDefFoundError}。
 */
final class CustomSuggestionCompat {

    private CustomSuggestionCompat() {
    }

    static void install() {
        try {
            Class.forName("net.minecraft.commands.suggestions.CustomSuggestion");
        } catch (ClassNotFoundException ignored) {
            return; // MC 26.1 ~ 26.3
        }
        HistorySuggestions.setProviderFactory(CustomSuggestionCompatImpl::create);
    }
}
