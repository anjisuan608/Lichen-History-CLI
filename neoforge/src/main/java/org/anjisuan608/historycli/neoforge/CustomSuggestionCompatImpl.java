package org.anjisuan608.historycli.neoforge;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.server.MinecraftServer;
import org.anjisuan608.historycli.HistorySuggestions;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** MC 26.4+ 原生 {@link ServerOnlyCustomSuggestion} 实现（由 {@link CustomSuggestionCompat} 按需加载）。 */
final class CustomSuggestionCompatImpl {

    private CustomSuggestionCompatImpl() {
    }

    static SuggestionProvider<?> create(List<String> candidates) {
        return new ServerOnlyCustomSuggestion() {
            @Override
            public CompletableFuture<Suggestions> generate(
                    CommandContext<? extends SuggestionContext> ctx,
                    SuggestionsBuilder builder) {
                return HistorySuggestions.complete(candidates, builder);
            }

            @Override
            public CompletableFuture<Suggestions> generate(
                    MinecraftServer server,
                    CommandContext<? extends SuggestionContext> ctx,
                    SuggestionsBuilder builder) {
                return HistorySuggestions.complete(candidates, builder);
            }
        }.toBrigadier();
    }
}
