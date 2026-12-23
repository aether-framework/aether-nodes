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

package de.splatgames.aether.nodes.ide.assist;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Offers the actions of a language that do not come from a diagnostic, such as sorting keys or extracting a name.
 *
 * <p>The fixes that diagnostics carry are offered without a provider. Do not return them here again; a
 * {@link QuickFixPolicy} changes how they look.
 *
 * <h2>What the host does with the result</h2>
 * It removes the actions that the request does not want, keeps the order of the rest and cuts it at
 * {@link de.splatgames.aether.nodes.ide.IdeLimits#maxCodeActions()}. Every edit has to fit the text of its file in the
 * revision of the context: a file unknown to the host, a file without text or a range beyond the text is a mistake of
 * the provider and fails the request.
 *
 * <p>A language server then leaves out every action, and every fix of a diagnostic, that would edit a file the client
 * cannot safely change. An open document is always allowed. A closed one has to be a {@code file:} resource whose text
 * on disk is still the one the edit was computed for, and has to lie in one of the workspace folders when the client
 * named some. Without workspace folders every {@code file:} resource is allowed. A closed file that is an open document
 * or another target of the edit under a second name, for example through a link, is left out as well.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=codeActionProvider :
 * final CodeActionProvider provider = new CodeActionProvider() {
 *     @NotNull
 *     @Override
 *     public List<CodeAction> actions(@NotNull final FeatureContext context,
 *                                     @NotNull final CodeActionRequest request,
 *                                     @NotNull final List<FileDiagnostic> diagnostics) {
 *         return List.of(CodeAction.lazy("Sort words", CodeActionKind.SOURCE, "sort"));
 *     }
 *
 *     @Nullable
 *     @Override
 *     public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
 *         final String text = context.text().asString();
 *         final String sorted = Stream.of(text.split(" ")).sorted().collect(Collectors.joining(" "));
 *         return "sort".equals(data) && !sorted.equals(text)
 *                 ? WorkspaceEdit.builder()
 *                         .replace(context.file(), TextRange.of(0, text.length()), sorted)
 *                         .build()
 *                 : null;
 *     }
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .codeActions(provider, Set.of(CodeActionKind.SOURCE))
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final FileId file = open(host, "c a b");
 *     final Analysis analysis = host.snapshot();
 *     final CodeAction offered = analysis.codeActions(
 *             CodeActionRequest.of(file, TextRange.of(0, 0)), Cancellation.NONE).getFirst();
 *     final WorkspaceEdit edit = analysis.resolveCodeAction(file, offered.data(), Cancellation.NONE);
 *     return offered.title() + " -> " + edit.edits(file).getFirst().newText();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and lifetime</h2>
 * Implementations must be thread-safe because several requests may invoke one provider concurrently. A language server
 * makes a call up to four times for one request when changes interrupt it. A call runs on the request thread
 * under an open snapshot. Implementations poll {@link FeatureContext#cancellation()} during work proportional to input
 * and do not keep the context.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CodeAction
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface CodeActionProvider {

    /**
     * Computes the actions for one place.
     *
     * <p>An editor may ask on every move of the caret. Look at {@link CodeActionRequest#wants} before expensive work,
     * and offer an action that is expensive to compute as {@link CodeAction#lazy}. Do the same with an edit that has to
     * find every use in other files. For a complete edit, a language server compares only the files it changes with the
     * disk; for a lazy one that the user picked, all files the analysis has read. A client that takes only complete
     * edits gets the lazy ones computed with the offer. The server then compares the files that this provider read.
     *
     * @param context the active request context
     * @param request the place and the wanted kinds
     * @param diagnostics the diagnostics that touch the range, sorted by start and end, so that nobody checks the file
     *         twice; the same problem with the same suggestions appears once, however many files that include this one
     *         report it, see {@link CodeActionRequest#withCheckedFiles}; empty when a check failed
     * @return the actions in the order in which the editor should show them; empty when none applies
     */
    @NotNull
    List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final CodeActionRequest request,
                             @NotNull @Unmodifiable final List<FileDiagnostic> diagnostics);

    /**
     * Computes the edit of an action that {@link #actions} offered with {@link CodeAction#lazy}.
     *
     * <p>The host calls this only in the revision that offered the action, so the text is the same. The data can come
     * back from an editor, so return {@code null} for data that this provider never gave out.
     *
     * @param context the active request context for the file the action was offered in
     * @param data the data of the action
     * @return a non-empty edit, or {@code null} when there is nothing to change; picking the action then does nothing.
     *         The default implementation returns {@code null}
     */
    @Nullable
    default WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
        return null;
    }
}
