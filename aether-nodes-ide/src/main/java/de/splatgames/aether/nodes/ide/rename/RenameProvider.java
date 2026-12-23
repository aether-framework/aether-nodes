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

package de.splatgames.aether.nodes.ide.rename;

import de.splatgames.aether.nodes.ide.FeatureContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Renames what a name stands for, in every file that uses it.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=renameProvider :
 * final RenameProvider provider = new RenameProvider() {
 *     @Nullable
 *     @Override
 *     public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
 *         final SyntaxToken word = wordTouching(context, offset);
 *         return word == null ? null : RenameTarget.of(word.range());
 *     }
 *
 *     @NotNull
 *     @Override
 *     public RenameResult rename(@NotNull final FeatureContext context,
 *                                @NotNull final RenameTarget target,
 *                                @NotNull final String newName) {
 *         if (!newName.matches("[a-z]+")) {
 *             return RenameRefusal.of("a word has only the letters a to z");
 *         }
 *         final String oldName = target.placeholder();
 *         final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
 *         for (final SyntaxToken word : NavigationSnippets.words(context)) {
 *             if (word.text().equals(newName)) {
 *                 return RenameRefusal.of("the word `" + newName + "` is already used")
 *                         .withPlace(new FileRange(context.file(), word.range()));
 *             }
 *             if (word.text().equals(oldName)) {
 *                 edit.replace(context.file(), word.range(), newName);
 *             }
 *         }
 *         return RenameResult.of(edit.build());
 *     }
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(NavigationSnippets.SYNTAX)
 *         .rename(provider)
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>What the provider decides</h2>
 * Only the language knows its scopes. The provider finds every use, decides whether the new name is valid, and looks
 * for conflicts in every file that the edit touches. When one place cannot be changed, it refuses; it never returns a
 * part of the changes. Name each place once: a {@link de.splatgames.aether.nodes.ide.WorkspaceEdit} rejects the same
 * replacement given twice, so a provider that finds a use on two ways removes the duplicate.
 *
 * <h2>What the host guarantees</h2>
 * Both methods of one rename see the same texts. Every edit is checked against the text of its file: an unknown file,
 * a file without text, a range beyond the text, two edits that conflict and an edit without any change are mistakes of
 * the provider and fail the request. An edit with more replacements than
 * {@link de.splatgames.aether.nodes.ide.IdeLimits#maxRenameEdits()} becomes a refusal and is never shortened.
 *
 * <p>A language server also refuses the whole rename when it would edit a file the client cannot safely change. An open
 * document is always allowed. A closed one has to be a {@code file:} resource, has to lie in one of the workspace
 * folders when the client named some, and must not be an open document or another file of the edit under a second name,
 * for example through a link. A provider that knows such files, for example a bundled library, refuses itself and says
 * why.
 *
 * <p>Before the server sends an edit or a refusal, it compares every closed file that the host has loaded with the
 * disk. When one of them changed without a report, the user is asked to try again, and the next call sees the new text.
 *
 * <h2>Names that come out of macros</h2>
 * In a language with a preprocessor a use can stand in an expansion and have no place of its own in a file. Map the
 * uses with {@code ExpansionNavigator.renameFeasibility} of the module {@code aether-nodes-preprocess}, and turn a
 * rejected mapping into a {@link RenameRefusal}.
 *
 * <h2>Thread safety and lifetime</h2>
 * Implementations must be thread-safe because several requests may invoke one provider concurrently. A language server
 * makes a call up to four times for one request when changes interrupt it. A call runs on the request thread
 * under an open snapshot and must not block. Implementations poll {@link FeatureContext#cancellation()} during work
 * proportional to input and do not keep the context.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see de.splatgames.aether.nodes.ide.LanguageFeatures.Builder#rename(RenameProvider)
 */
@ApiStatus.Experimental
@ApiStatus.OverrideOnly
public interface RenameProvider {

    /**
     * Checks the place before the user types a new name.
     *
     * <p>An editor calls this on the key press, so look at the name only and do not search for its uses. The host calls
     * it again in front of every {@link #rename}, because the text may have changed since.
     *
     * @param context the active request context
     * @param offset the caret, from zero to the length of the text; a caret directly behind a name belongs to it
     * @return the name to edit, a refusal with its reason, or {@code null} when nothing at the caret has a name
     */
    @Nullable
    RenamePreparation prepare(@NotNull final FeatureContext context,
                              @Range(from = 0, to = Integer.MAX_VALUE) final int offset);

    /**
     * Computes every change of the rename, or refuses it.
     *
     * <p>The host has just called {@link #prepare} with the same context, and passes on the target it returned. The new
     * name is not empty, has at most 1,024 UTF-16 units and no line break or other control character, and
     * differs from the placeholder. It can be blank, because a quoted name may be blank. Whether it is a valid and free
     * name is decided here.
     *
     * @param context the active request context
     * @param target the target of {@link #prepare}; its {@linkplain RenameTarget#placeholder() placeholder} is never
     *         {@code null} here, because the host fills in the text of the range when it is missing
     * @param newName the name that the user typed
     * @return an edit with every change in every file, or a refusal
     */
    @NotNull
    RenameResult rename(@NotNull final FeatureContext context, @NotNull final RenameTarget target,
                        @NotNull final String newName);
}
