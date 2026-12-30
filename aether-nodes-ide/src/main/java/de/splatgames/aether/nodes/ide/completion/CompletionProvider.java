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

package de.splatgames.aether.nodes.ide.completion;

import de.splatgames.aether.nodes.ide.FeatureContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Offers what can be written at one place of a file.
 *
 * <p>A language registers one provider. It decides which places complete at all, what is offered there and which text
 * a proposal replaces. Narrowing the list to the typed prefix is optional: a client filters what it receives, and the
 * host narrows a list that is longer than {@link de.splatgames.aether.nodes.ide.IdeLimits#maxCompletionItems()}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=completionAtCaret :
 * final CompletionProvider provider = (context, offset, trigger) -> {
 *     final TextRange word = CompletionList.wordRange(
 *             context.text(), offset, Character::isJavaIdentifierPart);
 *     return CompletionList.of(word, List.of(
 *             CompletionItem.of("port", CompletionKind.PROPERTY).withDetail("int"),
 *             CompletionItem.of("host", CompletionKind.PROPERTY).withDetail("string")));
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .completion(provider, Set.of('.'))
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///completion.words", "a po");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///completion.words"));
 *     final CompletionList list = analysis.completion(
 *             new FilePosition(file, 4), CompletionTrigger.invoked(), Cancellation.NONE);
 *     return list.range().start() + ".." + list.range().end() + " " + list.items().getFirst().label();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Details on selection</h2>
 * A list is shown on every keystroke, its documentation only for the selected item. An item with
 * {@link CompletionItem#withData(String) data} is resolved when the user selects it:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=completionResolve :
 * final CompletionProvider provider = new CompletionProvider() {
 *     @NotNull
 *     @Override
 *     public CompletionList complete(@NotNull final FeatureContext context, final int offset,
 *                                    @NotNull final CompletionTrigger trigger) {
 *         return CompletionList.of(TextRange.empty(offset), List.of(
 *                 CompletionItem.of("port", CompletionKind.PROPERTY).withData("option:port")));
 *     }
 *
 *     @Nullable
 *     @Override
 *     public CompletionDetails resolve(@NotNull final FeatureContext context,
 *                                      @NotNull final String data) {
 *         return data.equals("option:port")
 *                 ? CompletionDetails.of()
 *                         .withDocumentation(Markup.markdown("The port to **listen** on."))
 *                 : null;
 *     }
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .completion(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///resolve.words", "");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///resolve.words"));
 *     final CompletionItem selected = analysis.completion(
 *             new FilePosition(file, 0), CompletionTrigger.invoked(), Cancellation.NONE)
 *             .items().getFirst();
 *     final CompletionDetails details = analysis.resolveCompletion(
 *             file, selected.data(), Cancellation.NONE);
 *     return details == null ? "gone" : details.documentation().value();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Changes elsewhere in the file</h2>
 * An item may change other places of the file, for example add an import for the chosen name. Such edits are part of
 * the item, see {@link CompletionItem#withAdditionalEdits(java.util.List)}, or are computed on selection for an item
 * marked with {@link CompletionItem#withLazyEdits(boolean)}:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=completionEdits :
 * final CompletionProvider provider = new CompletionProvider() {
 *     @NotNull
 *     @Override
 *     public CompletionList complete(@NotNull final FeatureContext context, final int offset,
 *                                    @NotNull final CompletionTrigger trigger) {
 *         return CompletionList.of(
 *                 CompletionList.wordRange(context.text(), offset, Character::isLetter),
 *                 List.of(CompletionItem.of("max", CompletionKind.FUNCTION)
 *                         .withData("max").withLazyEdits(true)));
 *     }
 *
 *     @NotNull
 *     @Override
 *     public CompletionDetails resolve(@NotNull final FeatureContext context,
 *                                      @NotNull final String data) {
 *         return CompletionDetails.of().withAdditionalEdits(List.of(
 *                 new TextReplacement(TextRange.empty(0), "import " + data + "\n")));
 *     }
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .completion(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///edits.words", "\nma");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///edits.words"));
 *     final CompletionDetails details = analysis.resolveCompletion(
 *             file, "max", Cancellation.NONE);
 *     return details.additionalEdits().getFirst().newText();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and lifetime</h2>
 * Implementations must be thread-safe because several requests may invoke one provider concurrently. A language server
 * makes a call up to four times for one request when changes interrupt it. A call runs on the request thread
 * under an open snapshot and must not block. Implementations poll {@link FeatureContext#cancellation()} during work
 * proportional to input: the user goes on typing, and every change cancels the running request and waits for it. They
 * retain neither the context nor mutable inputs reachable from the result.
 *
 * <h2>Performance</h2>
 * Clients ask while the user types. Compute what the whole file needs in a memoized query and read it through
 * {@link FeatureContext#query}, and leave documentation to {@link #resolve}. For a client that cannot wait for
 * additional edits, the language server calls {@link #resolve} for every item of every list that promises them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CompletionList
 * @see CompletionItem
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface CompletionProvider {

    /**
     * Returns the proposals for one caret offset.
     *
     * <p>The order of the items is the order in which a client shows them, best first. The range of the list, and the
     * range of every item with an edit of its own, lies on the line of the caret and contains or touches the caret. A
     * list that breaks this rule fails the request. Additional edits lie within the text and do not collide with the
     * range their item replaces; the language server leaves out an item that breaks this rule and reports it.
     *
     * @param context the active request context
     * @param offset the current-text UTF-16 offset in {@code 0..context.text().length()}; an offset from the language
     *               server is never inside a line break or a surrogate pair
     * @param trigger what made the client ask
     * @return the proposals, or {@link CompletionList#empty(int)} when nothing can be written here
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    CompletionList complete(@NotNull final FeatureContext context,
                            @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                            @NotNull final CompletionTrigger trigger);

    /**
     * Loads the detail, the documentation and the additional edits of one item when the user selects it.
     *
     * <p>The call runs in the current revision, which may be newer than the one the item came from, because users type
     * while the list is open. Look the symbol up again by its data, never by an offset stored in it. The data comes
     * back from the client and is not guaranteed to be a value this provider wrote, so an unknown one is answered with
     * {@code null}.
     *
     * <p>A client may insert the chosen word before the answer is there. That change cancels the running call, and the
     * language server calls the method again with the new text, up to three more times for one item. The word itself is
     * then already part of the text.
     *
     * <p>Additional edits supplied here lie before the completed word, best on an earlier line; an insertion may stand
     * directly before a word that is not empty. The user goes on typing the word, so an editor moves or drops an edit
     * behind it. The language server refuses such an edit. A change behind the word belongs to the item of the list,
     * see {@link CompletionItem#withAdditionalEdits(java.util.List)}.
     *
     * <p>Additional edits are allowed only for an item marked with {@link CompletionItem#withLazyEdits(boolean)}. The
     * method is then also called while a list is built, once for each marked item, when the client cannot wait for
     * them.
     *
     * <p>The default returns {@code null}, which suits a provider whose items are complete from the start.
     *
     * @param context the active request context
     * @param data the data of the selected item
     * @return the details, or {@code null} when the symbol is gone; the client then keeps the item as it is
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    default CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data) {
        return null;
    }
}
