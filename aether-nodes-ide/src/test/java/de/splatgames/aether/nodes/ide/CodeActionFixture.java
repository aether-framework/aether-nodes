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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Builds hosts, diagnostics with fixes and requests for the code action tests.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CodeActionFixture {

    /**
     * File that most tests ask about.
     */
    @NotNull
    static final VfsPath MAIN = VfsPath.of("mem:///main.tiny");

    /**
     * Second file, included by the first.
     */
    @NotNull
    static final VfsPath OTHER = VfsPath.of("mem:///other.tiny");

    /**
     * Policy that marks every fix as preferred and for fix-all.
     */
    @NotNull
    static final QuickFixPolicy MARK_ALL = (context, diagnostic, suggestion) ->
            QuickFix.of(suggestion).withPreferred(true).withFixAll(true);

    /**
     * Prevents construction of the fixture holder.
     */
    private CodeActionFixture() {
    }

    /**
     * Opens a host whose main file has diagnostics.
     *
     * @param text the text of the main file
     * @param reported computes the diagnostics of the main file
     * @param features registers further providers
     * @return the caller-owned host
     */
    @NotNull
    static AnalysisHost open(@NotNull final String text,
                             @NotNull final Function<FeatureContext, List<Diagnostic>> reported,
                             @NotNull final UnaryOperator<LanguageFeatures.Builder> features) {
        final LanguageFeatures.Builder builder = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .diagnostics((context, diagnostics) -> {
                    if (context.path().equals(MAIN)) {
                        reported.apply(context).forEach(diagnostics::emit);
                    }
                });
        final AnalysisHost host = AnalysisHost.builder(features.apply(builder).build()).build();
        set(host, MAIN, text);
        return host;
    }

    /**
     * Replaces the overlay of one file.
     *
     * @param host the host to change
     * @param path the file
     * @param text its new text
     */
    static void set(@NotNull final AnalysisHost host, @NotNull final VfsPath path, @NotNull final String text) {
        host.apply(WorkspaceChange.builder().setOverlay(path, text, List.of()).build());
    }

    /**
     * Creates a warning with fixes.
     *
     * @param span the place of the warning
     * @param message its message
     * @param suggestions the fixes in order
     * @return the diagnostic
     */
    @NotNull
    static Diagnostic problem(@NotNull final Span span, @NotNull final String message,
                              @NotNull final Suggestion... suggestions) {
        return Diagnostic.builder(Severity.WARNING, Message.text(message)).primary(span, null).build()
                .withSuggestions(List.of(suggestions));
    }

    /**
     * Creates a machine-applicable fix.
     *
     * @param message its message
     * @param edits its edits
     * @return the suggestion
     */
    @NotNull
    static Suggestion fix(@NotNull final String message, @NotNull final TextEdit... edits) {
        return Suggestion.of(Message.text(message), Applicability.MACHINE_APPLICABLE, List.of(edits));
    }

    /**
     * Asks about the main file.
     *
     * @param host the host to ask
     * @param start the start of the range
     * @param end the end of the range
     * @param only the wanted kinds; none for no filter
     * @return the actions
     */
    @NotNull
    static List<CodeAction> ask(@NotNull final AnalysisHost host, final int start, final int end,
                                @NotNull final CodeActionKind... only) {
        final Analysis analysis = host.snapshot();
        return analysis.codeActions(CodeActionRequest.of(file(analysis, MAIN), TextRange.of(start, end))
                .withOnly(List.of(only)), Cancellation.NONE);
    }

    /**
     * Returns the id of a file the host knows.
     *
     * @param analysis the current analysis
     * @param path the file
     * @return its id
     */
    @NotNull
    static FileId file(@NotNull final Analysis analysis, @NotNull final VfsPath path) {
        return Objects.requireNonNull(analysis.fileId(path), "file id of " + path);
    }

    /**
     * Applies the edits of one file the way an editor does.
     *
     * @param text the text of the file
     * @param edits its edits, sorted and free of conflicts
     * @return the changed text
     */
    @NotNull
    static String apply(@NotNull final String text, @NotNull final List<TextReplacement> edits) {
        String result = text;
        for (final TextReplacement edit : edits.reversed()) {
            result = edit.applyTo(result);
        }
        return result;
    }

    /**
     * Applies the edit of an action to the main file.
     *
     * @param host the host whose current text the action was offered for
     * @param action the action
     * @return the changed text
     */
    @NotNull
    static String applied(@NotNull final AnalysisHost host, @NotNull final CodeAction action) {
        final Analysis analysis = host.snapshot();
        final FileId main = file(analysis, MAIN);
        final String text = analysis.parse(main, Cancellation.NONE).text().asString();
        return apply(text, Objects.requireNonNull(action.edit(), "edit").edits(main));
    }
}
