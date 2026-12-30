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

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides how the fixes that diagnostics carry are offered in an editor.
 *
 * <p>Without a policy every fix is offered with {@link QuickFix#of}: none is preferred and there is no fix-all. A
 * policy can hide a fix, give it a title and a kind, mark it as preferred and allow it in fix-all. It cannot change
 * the edit.
 *
 * <p>The host asks only about fixes that can be applied. A suggestion with
 * {@link de.splatgames.aether.nodes.diagnostic.suggest.Applicability#HAS_PLACEHOLDERS}, one inside the body of a macro
 * and one for a text that has changed since never reach the policy.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=quickFixPolicy :
 * final QuickFixPolicy policy = (context, diagnostic, suggestion) -> {
 *     final boolean safe = suggestion.applicability() == Applicability.MACHINE_APPLICABLE;
 *     return QuickFix.of(suggestion).withPreferred(safe).withFixAll(safe);
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .diagnostics(CodeActionSnippets::reportSpelling)
 *         .quickFixes(policy)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final FileId file = open(host, "colour of a colour");
 *     final CodeActionRequest caret = CodeActionRequest.of(file, TextRange.of(0, 0));
 *     final CodeActionRequest onSave = caret.withOnly(Set.of(CodeActionKind.SOURCE_FIX_ALL));
 *     return Stream.of(caret, onSave)
 *             .flatMap(request -> host.snapshot().codeActions(request, Cancellation.NONE).stream())
 *             .map(action -> action.kind() + ": " + action.title())
 *             .toList();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and lifetime</h2>
 * Implementations must be thread-safe because several requests may invoke one policy concurrently. A call runs on the
 * request thread under an open snapshot. Implementations do not keep the context.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see QuickFix
 */
@ApiStatus.Experimental
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface QuickFixPolicy {

    /**
     * Decides about one fix.
     *
     * <p>A request for a place asks about the diagnostics there; a request for fix-all asks about all diagnostics of
     * the file. So keep the decision cheap.
     *
     * @param context the active request context; its file is the one the diagnostic stands in
     * @param diagnostic the diagnostic that carries the fix
     * @param suggestion the fix, with its edits already moved to the text the user edits
     * @return the presentation, commonly built from {@link QuickFix#of}, or {@code null} to hide the fix
     */
    @Nullable
    QuickFix quickFix(@NotNull final FeatureContext context, @NotNull final FileDiagnostic diagnostic,
                      @NotNull final Suggestion suggestion);

    /**
     * Returns the title of the action that applies all fixes marked with {@link QuickFix#withFixAll}.
     *
     * @return one non-blank line; {@code "Apply all safe fixes"} unless overridden
     */
    @NotNull
    default String fixAllTitle() {
        return "Apply all safe fixes";
    }
}
