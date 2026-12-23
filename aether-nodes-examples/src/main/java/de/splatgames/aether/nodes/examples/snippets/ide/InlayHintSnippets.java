/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.splatgames.aether.nodes.examples.snippets.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Supplies complete inlay hint examples for public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class InlayHintSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private InlayHintSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Shows the length behind each word of a part of a document, and how often one of them is used. The first word is
     * longer than the data of a hint may be.
     *
     * @return the hints with their offsets, and one tooltip
     */
    @NotNull
    public static List<String> inlayHintProvider() {
        // @formatter:off
        // @start region="inlayHintProvider"
        final InlayHintProvider provider = new InlayHintProvider() {
            @NotNull
            @Override
            public List<InlayHint> hints(@NotNull final FeatureContext context,
                                         @NotNull final TextRange range) {
                final TokenAtOffset first = context.syntax().tree().root().tokenAtOffset(range.start());
                SyntaxToken token = first.left() != null ? first.left() : first.right();
                final List<InlayHint> hints = new ArrayList<>();
                while (token != null && token.range().start() <= range.end()) {
                    context.cancellation().checkCancelled();
                    if (!token.text().isBlank()) {
                        hints.add(InlayHint.of(token.range().end(), "(" + token.text().length() + ")")
                                .withData(Integer.toString(token.range().start())));
                    }
                    token = token.nextToken();
                }
                return hints;
            }

            @Nullable
            @Override
            public Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                final SyntaxToken token = context.syntax().tree().root()
                        .tokenAtOffset(Integer.parseInt(data)).right();
                final long uses = NavigationSnippets.words(context).stream()
                        .filter(word -> word.text().equals(token.text())).count();
                return Markup.plaintext("used " + uses + " times");
            }
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(NavigationSnippets.SYNTAX).inlayHints(provider).build();
        // @end
        // @formatter:on
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final VfsPath path = VfsPath.of("mem:///hints.words");
            final String text = "x".repeat(5_000) + " a bcd a";
            host.apply(WorkspaceChange.builder().setOverlay(path, text, List.of()).build());
            final Analysis analysis = host.snapshot();
            final FileId file = analysis.fileId(path);
            final List<InlayHint> hints = analysis.inlayHints(file, TextRange.of(10, 5_002), Cancellation.NONE);
            final Markup tooltip = analysis.resolveInlayHint(file, hints.getLast().data(), Cancellation.NONE);
            return Stream.concat(hints.stream().map(hint -> hint.offset() + " " + hint.label()),
                    Stream.of(tooltip.value())).toList();
        }
    }

    /**
     * Creates one hint of each kind.
     *
     * @return the hints without their texts
     */
    @NotNull
    public static List<String> inlayHintForms() {
        // @formatter:off
        // @start region="inlayHintForms"
        // let speed = 5minute      let speed: int = 5minute = 300 s
        final InlayHint type = InlayHint.type(9, ": int");
        final InlayHint unit = InlayHint.of(19, "= 300 s").withPadding(true, false);
        // clamp(3, 9)              clamp(value: 3, limit: 9)
        final InlayHint parameter = InlayHint.parameter(6, "value:");
        // @end
        // @formatter:on
        return Stream.of(type, unit, parameter).map(InlayHint::toString).toList();
    }
}
