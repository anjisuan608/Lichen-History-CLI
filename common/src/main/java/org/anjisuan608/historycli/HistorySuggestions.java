package org.anjisuan608.historycli;

import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * 命令参数补齐（tab 补全）：打完主命令后建议可用的子命令/选项。
 * 供各平台（fabric/neoforge/forge）的 Brigadier 命令树使用。
 * 完整命令建议含 reload / -d / !!，普通命令仅 bash 标准子集（不含 ! 系列）。
 *
 * <p>MC 26.4+ 的客户端命令合并（{@code CustomSuggestion.castOrThrow}）要求所有
 * {@link SuggestionProvider} 都必须是 {@code CustomSuggestion$BrigadierWrapper} 实例；
 * 各 mod 平台在初始化时通过 {@link #setProviderFactory(Function)} 注入原生的
 * {@code CustomSuggestion#toBrigadier()} 工厂，而 MC 26.1~26.3 继续使用默认 lambda。</p>
 */
public final class HistorySuggestions {

    // 候选选项的单一事实源在 HistoryParser（增删子命令只改那一处，见其 FULL_OPTIONS 注释）
    private static final List<String> FULL = HistoryParser.FULL_OPTIONS;
    private static final List<String> PLAIN = HistoryParser.PLAIN_OPTIONS;

    private static volatile Function<List<String>, SuggestionProvider<?>> providerFactory;

    private HistorySuggestions() {
    }

    /** 由平台端在检测到 MC 26.4+ 的 {@code CustomSuggestion} 时注册原生包装工厂。 */
    public static void setProviderFactory(Function<List<String>, SuggestionProvider<?>> factory) {
        providerFactory = factory;
    }

    /** 统一补全实现，供平台原生 {@code CustomSuggestion} 复用。 */
    public static CompletableFuture<Suggestions> complete(List<String> candidates, SuggestionsBuilder builder) {
        String input = builder.getRemaining();
        for (String c : candidates) {
            if (c.startsWith(input)) {
                builder.suggest(c);
            }
        }
        return builder.buildFuture();
    }

    /** 返回建议提供器；allowFull=true 时建议完整子命令（含 !!），否则普通子集。 */
    @SuppressWarnings("unchecked")
    public static <S> SuggestionProvider<S> suggest(boolean allowFull) {
        List<String> candidates = allowFull ? FULL : PLAIN;
        Function<List<String>, SuggestionProvider<?>> factory = providerFactory;
        if (factory != null) {
            return (SuggestionProvider<S>) factory.apply(candidates);
        }
        return (ctx, builder) -> complete(candidates, builder);
    }
}
