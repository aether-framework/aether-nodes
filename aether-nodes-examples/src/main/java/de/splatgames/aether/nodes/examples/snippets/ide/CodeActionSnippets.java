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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Supplies complete quick-fix and code-action examples for public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class CodeActionSnippets {

    /**
     * Word language of the navigation examples.
     */
    @NotNull
    private static final SyntaxProvider SYNTAX = NavigationSnippets.SYNTAX;

    /**
     * Prevents construction of the snippet container.
     */
    private CodeActionSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Marks machine-applicable fixes and returns the actions at the caret and those of a save.
     *
     * @return kind and title of each action
     */
    @NotNull
    public static List<String> quickFixPolicy() {
        // @formatter:off
        // @start region="quickFixPolicy"
        final QuickFixPolicy policy = (context, diagnostic, suggestion) -> {
            final boolean safe = suggestion.applicability() == Applicability.MACHINE_APPLICABLE;
            return QuickFix.of(suggestion).withPreferred(safe).withFixAll(safe);
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .diagnostics(CodeActionSnippets::reportSpelling)
                .quickFixes(policy)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final FileId file = open(host, "colour of a colour");
            final CodeActionRequest caret = CodeActionRequest.of(file, TextRange.of(0, 0));
            final CodeActionRequest onSave = caret.withOnly(Set.of(CodeActionKind.SOURCE_FIX_ALL));
            return Stream.of(caret, onSave)
                    .flatMap(request -> host.snapshot().codeActions(request, Cancellation.NONE).stream())
                    .map(action -> action.kind() + ": " + action.title())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Offers an action whose edit is computed when the user picks it.
     *
     * @return {@code "Sort words -> a b c"}
     */
    @NotNull
    public static String codeActionProvider() {
        // @formatter:off
        // @start region="codeActionProvider"
        final CodeActionProvider provider = new CodeActionProvider() {
            @NotNull
            @Override
            public List<CodeAction> actions(@NotNull final FeatureContext context,
                                            @NotNull final CodeActionRequest request,
                                            @NotNull final List<FileDiagnostic> diagnostics) {
                return List.of(CodeAction.lazy("Sort words", CodeActionKind.SOURCE, "sort"));
            }

            @Nullable
            @Override
            public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
                final String text = context.text().asString();
                final String sorted = Stream.of(text.split(" ")).sorted().collect(Collectors.joining(" "));
                return "sort".equals(data) && !sorted.equals(text)
                        ? WorkspaceEdit.builder()
                                .replace(context.file(), TextRange.of(0, text.length()), sorted)
                                .build()
                        : null;
            }
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .codeActions(provider, Set.of(CodeActionKind.SOURCE))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final FileId file = open(host, "c a b");
            final Analysis analysis = host.snapshot();
            final CodeAction offered = analysis.codeActions(
                    CodeActionRequest.of(file, TextRange.of(0, 0)), Cancellation.NONE).getFirst();
            final WorkspaceEdit edit = analysis.resolveCodeAction(file, offered.data(), Cancellation.NONE);
            return offered.title() + " -> " + edit.edits(file).getFirst().newText();
        }
        // @end
        // @formatter:on
    }

    /**
     * Reports every {@code colour} with a fix.
     *
     * @param context file context
     * @param diagnostics receiver of the diagnostics
     */
    private static void reportSpelling(@NotNull final FeatureContext context,
                                       @NotNull final Diagnostics diagnostics) {
        final String text = context.text().asString();
        for (int at = text.indexOf("colour"); at >= 0; at = text.indexOf("colour", at + 1)) {
            final Span word = context.unit().span(at, at + "colour".length());
            diagnostics.emit(Diagnostic.warning(word, "British spelling").withSuggestions(List.of(Suggestion.of(
                    Message.text("write `color`"), Applicability.MACHINE_APPLICABLE,
                    List.of(TextEdit.replace(word, "color"))))));
        }
    }

    /**
     * Opens one document.
     *
     * @param host host that receives the text
     * @param text text of the document
     * @return id of the document
     */
    @NotNull
    private static FileId open(@NotNull final AnalysisHost host, @NotNull final String text) {
        final VfsPath path = VfsPath.of("mem:///actions.words");
        host.apply(WorkspaceChange.builder().setOverlay(path, text, List.of()).build());
        return Objects.requireNonNull(host.snapshot().fileId(path));
    }
}
