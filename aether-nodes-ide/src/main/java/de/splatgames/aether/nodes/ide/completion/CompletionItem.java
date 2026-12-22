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

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one proposal of a completion list.
 *
 * <p>An item starts with a label and a kind. Without further calls the label is what the client shows, matches against
 * the typed prefix and writes into the text. {@link #withFilterText(String)} and {@link #withInsertText(String)}
 * separate these roles, for example for a quoted name that is found without its quotes.
 *
 * <p>The item replaces the range of its {@link CompletionList}. An item that has to replace something else carries an
 * edit of its own, see {@link #withEdit(TextReplacement)}. Changes elsewhere in the file, such as an import line for
 * the chosen name, come with {@link #withAdditionalEdits(List)}.
 *
 * <p>The place in the list decides the order in which a client shows the items; an item has no sort text.
 *
 * <p>Instances are immutable and thread-safe. Every {@code with} method returns a copy.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CompletionList#of
 */
public final class CompletionItem {

    /**
     * Largest accepted length of {@link #data()} in UTF-16 code units.
     *
     * <p>The data of every item travels to the client with each list and back on selection, so it is a key and not a
     * store.
     */
    public static final int MAX_DATA_LENGTH = 4_096;

    /**
     * Largest number of label characters in {@link #toString()}.
     */
    private static final int MAX_RENDERED_LABEL_LENGTH = 64;

    /**
     * Text shown in the list, never empty and on one line.
     */
    @NotNull
    private final String label;

    /**
     * Kind that selects the icon.
     */
    @NotNull
    private final CompletionKind kind;

    /**
     * Optional one-line type or signature.
     */
    @Nullable
    private final String detail;

    /**
     * Optional documentation that is known from the start.
     */
    @Nullable
    private final Markup documentation;

    /**
     * Text that accepting the item writes; equals the text of an own edit.
     */
    @NotNull
    private final String insertText;

    /**
     * Optional edit with a range of its own.
     */
    @Nullable
    private final TextReplacement edit;

    /**
     * Text a client matches against what the user typed.
     */
    @NotNull
    private final String filterText;

    /**
     * Whether the proposal should no longer be used.
     */
    private final boolean deprecated;

    /**
     * Whether a client selects this item first.
     */
    private final boolean preselected;

    /**
     * Optional value that identifies the item when it is resolved.
     */
    @Nullable
    private final String data;

    /**
     * Immutable changes outside the completed word, sorted by place and free of collisions.
     */
    @NotNull
    private final List<TextReplacement> additionalEdits;

    /**
     * Whether resolving the item supplies its additional edits.
     */
    private final boolean lazyEdits;

    /**
     * Offset in the insert text where the caret stands afterwards, or {@code null} for its end.
     */
    @Nullable
    private final Integer caret;

    /**
     * Stores validated components.
     *
     * @param label text shown in the list
     * @param kind kind that selects the icon
     * @param detail optional one-line detail
     * @param documentation optional documentation
     * @param insertText text to write, equal to the text of {@code edit} when present
     * @param edit optional edit with a range of its own
     * @param filterText text to match against the typed prefix
     * @param deprecated whether the proposal should no longer be used
     * @param preselected whether a client selects this item first
     * @param data optional value for resolving
     * @param additionalEdits immutable changes outside the completed word
     * @param lazyEdits whether resolving supplies the additional edits
     * @param caret valid offset in {@code insertText}, or {@code null} for its end
     */
    private CompletionItem(@NotNull final String label,
                           @NotNull final CompletionKind kind,
                           @Nullable final String detail,
                           @Nullable final Markup documentation,
                           @NotNull final String insertText,
                           @Nullable final TextReplacement edit,
                           @NotNull final String filterText,
                           final boolean deprecated,
                           final boolean preselected,
                           @Nullable final String data,
                           @NotNull final List<TextReplacement> additionalEdits,
                           final boolean lazyEdits,
                           @Nullable final Integer caret) {
        this.label = label;
        this.kind = kind;
        this.detail = detail;
        this.documentation = documentation;
        this.insertText = insertText;
        this.edit = edit;
        this.filterText = filterText;
        this.deprecated = deprecated;
        this.preselected = preselected;
        this.data = data;
        this.additionalEdits = additionalEdits;
        this.lazyEdits = lazyEdits;
        this.caret = caret;
    }

    /**
     * Creates an item that inserts and filters by its label.
     *
     * @param label the text shown in the list
     * @param kind the kind that selects the icon
     * @return a new item without detail, documentation, own edit, data and additional edits
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code label} is empty or contains a line break
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static CompletionItem of(@NotNull final String label, @NotNull final CompletionKind kind) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(kind, "kind");
        if (label.isEmpty()) {
            throw new IllegalArgumentException("a completion label must not be empty");
        }
        if (label.indexOf('\n') >= 0 || label.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("a completion label must not contain a line break");
        }
        return new CompletionItem(label, kind, null, null, label, null, label, false, false, null,
                List.of(), false, null);
    }

    /**
     * Copies the item with a short addition such as its type or signature.
     *
     * @param detail the text shown beside the label, on one line
     * @return a new item with the changed part
     * @throws NullPointerException if {@code detail} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withDetail(@NotNull final String detail) {
        return new CompletionItem(this.label, this.kind, Objects.requireNonNull(detail, "detail"), this.documentation,
                this.insertText, this.edit, this.filterText, this.deprecated, this.preselected, this.data,
                this.additionalEdits, this.lazyEdits, this.caret);
    }

    /**
     * Copies the item with documentation that is known from the start.
     *
     * <p>Documentation that costs time belongs into {@link CompletionProvider#resolve}, because it is computed there
     * for the selected item only.
     *
     * @param documentation the documentation to show beside the list
     * @return a new item with the changed part
     * @throws NullPointerException if {@code documentation} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withDocumentation(@NotNull final Markup documentation) {
        return new CompletionItem(this.label, this.kind, this.detail,
                Objects.requireNonNull(documentation, "documentation"),
                this.insertText, this.edit, this.filterText, this.deprecated, this.preselected, this.data,
                this.additionalEdits, this.lazyEdits, this.caret);
    }

    /**
     * Copies the item with the text that accepting it writes.
     *
     * <p>The text is inserted as it is and may contain line breaks. It brings the indentation of its further lines
     * itself: the language server tells the client not to add any. A client that does not know this instruction decides
     * on its own. An edit of the item keeps its range and takes the
     * new text; the place of {@link #withCaret(int)} is removed.
     *
     * @param text the text to write; the default is the label
     * @return a new item with the changed part
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withInsertText(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final TextReplacement changed = this.edit == null ? null : new TextReplacement(this.edit.range(), text);
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                text, changed, this.filterText, this.deprecated, this.preselected, this.data,
                this.additionalEdits, this.lazyEdits, null);
    }

    /**
     * Copies the item with an edit that replaces a range of its own instead of the range of the list.
     *
     * <p>The text of the edit becomes the insert text. The range follows the rule of the list range: it lies on the
     * line of the caret and contains or touches the caret. The place of {@link #withCaret(int)} is removed.
     *
     * @param edit the range to replace and the text to write
     * @return a new item with the changed part
     * @throws NullPointerException if {@code edit} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withEdit(@NotNull final TextReplacement edit) {
        Objects.requireNonNull(edit, "edit");
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                edit.newText(), edit, this.filterText, this.deprecated, this.preselected, this.data,
                this.additionalEdits, this.lazyEdits, null);
    }

    /**
     * Copies the item with the text that is matched against what the user typed.
     *
     * @param text the text to match, not empty; the default is the label
     * @return a new item with the changed part
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty, because no typed text would find the item
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withFilterText(@NotNull final String text) {
        if (Objects.requireNonNull(text, "text").isEmpty()) {
            throw new IllegalArgumentException("a completion filter text must not be empty");
        }
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                this.insertText, this.edit, text,
                this.deprecated, this.preselected, this.data,
                this.additionalEdits, this.lazyEdits, this.caret);
    }

    /**
     * Copies the item with a mark for proposals that should no longer be used.
     *
     * @param deprecated whether a client strikes the item through
     * @return a new item with the changed part
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withDeprecated(final boolean deprecated) {
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                this.insertText, this.edit, this.filterText, deprecated, this.preselected, this.data,
                this.additionalEdits, this.lazyEdits, this.caret);
    }

    /**
     * Copies the item with a wish to be selected when the list opens.
     *
     * <p>At most one item of a list should ask for it; a client chooses among several.
     *
     * @param preselected whether a client selects this item first
     * @return a new item with the changed part
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withPreselected(final boolean preselected) {
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                this.insertText, this.edit, this.filterText, this.deprecated, preselected, this.data,
                this.additionalEdits, this.lazyEdits, this.caret);
    }

    /**
     * Copies the item with a value that identifies it, which makes it resolvable.
     *
     * <p>The client returns the value to {@link CompletionProvider#resolve} when the user selects the item. It is sent
     * to the client in plain text.
     *
     * @param data a key by which the provider finds the symbol again, not an offset
     * @return a new item with the changed part
     * @throws NullPointerException if {@code data} is {@code null}
     * @throws IllegalArgumentException if {@code data} is longer than {@link #MAX_DATA_LENGTH}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withData(@NotNull final String data) {
        if (Objects.requireNonNull(data, "data").length() > MAX_DATA_LENGTH) {
            throw new IllegalArgumentException("completion data has " + data.length() + " characters, at most "
                    + MAX_DATA_LENGTH + " are allowed");
        }
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                this.insertText, this.edit, this.filterText, this.deprecated, this.preselected, data,
                this.additionalEdits, this.lazyEdits, this.caret);
    }

    /**
     * Copies the item with changes at other places of the same file, for example an import line for the chosen name.
     *
     * <p>The client applies them together with the item. All ranges are offsets in the text of the request. They
     * collide neither with each other nor with the range that the item replaces: replaced ranges may stand next to each
     * other, but an insertion touches no other edit. One insertion is excepted: it may stand directly before the
     * replaced range when that is not empty, such as an import line above a word at the start of its line. Text that
     * belongs directly behind the completed word goes into {@link #withInsertText(String)}.
     *
     * <p>The language server leaves out an item that breaks a rule about the text or the replaced range, and reports
     * it as {@code AN0975}; the other items of the list stay.
     *
     * <p>Every list carries the edits of all its items. When they are costly to find, or when there are many, leave
     * them to {@link CompletionProvider#resolve} and mark the item with {@link #withLazyEdits(boolean)}.
     *
     * @param edits the changes in any order; an empty list removes them
     * @return a new item with the changed part
     * @throws NullPointerException if {@code edits} or an edit is {@code null}
     * @throws IllegalArgumentException if two edits overlap or insert at the same place
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withAdditionalEdits(@NotNull final List<TextReplacement> edits) {
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                this.insertText, this.edit, this.filterText, this.deprecated, this.preselected, this.data,
                AdditionalEdits.copyOf(edits), this.lazyEdits, this.caret);
    }

    /**
     * Copies the item with the promise that {@link CompletionProvider#resolve} supplies its additional edits.
     *
     * <p>The item needs {@link #withData(String) data}; a list with a marked item without data fails the request.
     *
     * <p><strong>What it costs.</strong> A client that can wait for the edits gets them when the user selects the
     * item. Any other client needs them in the list, so the language server then resolves every marked item of every
     * list, that is, on every keystroke, and uses nothing but the edits. Mark only the items that need an edit, and
     * keep the resolving of one item cheap, for example by reading memoized queries. An item whose resolving fails is
     * left out of such a list and reported.
     *
     * @param lazy whether resolving supplies the edits
     * @return a new item with the changed part
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withLazyEdits(final boolean lazy) {
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                this.insertText, this.edit, this.filterText, this.deprecated, this.preselected, this.data,
                this.additionalEdits, lazy, this.caret);
    }

    /**
     * Copies the item with the place where the caret stands after the item was accepted.
     *
     * <p>Without a place the caret stands behind the text. A function that takes arguments is easier to use when it
     * stands between the parentheses:
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=completionCaret :
     * final CompletionItem item = CompletionItem.of("max", CompletionKind.FUNCTION)
     *         .withInsertText("max()")
     *         .withCaret(4);
     * return item.insertText() + " " + item.caret();
     * }
     * <!-- @formatter:on -->
     *
     * <p>Not every client can place the caret. Such a client writes the same text and leaves the caret at its end. Set
     * the text first: {@link #withInsertText(String)} and {@link #withEdit(TextReplacement)} remove the place.
     *
     * @param offset an offset in {@link #insertText()}, from {@code 0} to its length
     * @return a new item with the changed part
     * @throws IllegalArgumentException if {@code offset} lies outside the text, or between the two halves of a
     *         surrogate pair or of a CR LF line break
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CompletionItem withCaret(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        final int length = this.insertText.length();
        if (offset < 0 || offset > length) {
            throw new IllegalArgumentException("caret " + offset + " lies outside the insert text of length " + length);
        }
        if (offset > 0 && offset < length
                && isPair(this.insertText.charAt(offset - 1), this.insertText.charAt(offset))) {
            throw new IllegalArgumentException("caret " + offset + " splits a surrogate pair or a line break");
        }
        return new CompletionItem(this.label, this.kind, this.detail, this.documentation,
                this.insertText, this.edit, this.filterText, this.deprecated, this.preselected, this.data,
                this.additionalEdits, this.lazyEdits, offset == length ? null : offset);
    }

    /**
     * Reports whether two adjacent characters belong together.
     *
     * @param first character before the caret
     * @param second character behind the caret
     * @return whether they form a surrogate pair or a CR LF line break
     */
    private static boolean isPair(final char first, final char second) {
        return Character.isSurrogatePair(first, second) || first == '\r' && second == '\n';
    }

    /**
     * Returns the text shown in the list.
     *
     * @return the label, not empty and without line breaks
     */
    @NotNull
    @Contract(pure = true)
    public String label() {
        return this.label;
    }

    /**
     * Returns the kind that selects the icon.
     *
     * @return the kind
     */
    @NotNull
    @Contract(pure = true)
    public CompletionKind kind() {
        return this.kind;
    }

    /**
     * Returns the short addition such as a type or signature.
     *
     * @return the detail, or {@code null} when none was set
     */
    @Nullable
    @Contract(pure = true)
    public String detail() {
        return this.detail;
    }

    /**
     * Returns the documentation that is known from the start.
     *
     * @return the documentation, or {@code null} when none was set
     */
    @Nullable
    @Contract(pure = true)
    public Markup documentation() {
        return this.documentation;
    }

    /**
     * Returns the text that accepting the item writes.
     *
     * @return the text of the own edit when there is one, else the configured text or the label
     */
    @NotNull
    @Contract(pure = true)
    public String insertText() {
        return this.insertText;
    }

    /**
     * Returns the edit with a range of its own.
     *
     * @return the edit, or {@code null} when the item replaces the range of its list
     */
    @Nullable
    @Contract(pure = true)
    public TextReplacement edit() {
        return this.edit;
    }

    /**
     * Returns the text that is matched against what the user typed.
     *
     * @return the configured text or the label, never empty
     */
    @NotNull
    @Contract(pure = true)
    public String filterText() {
        return this.filterText;
    }

    /**
     * Reports whether the proposal should no longer be used.
     *
     * @return whether the item is deprecated
     */
    @Contract(pure = true)
    public boolean deprecated() {
        return this.deprecated;
    }

    /**
     * Reports whether the item asks to be selected when the list opens.
     *
     * @return whether the item is preselected
     */
    @Contract(pure = true)
    public boolean preselected() {
        return this.preselected;
    }

    /**
     * Returns the value that identifies the item when it is resolved.
     *
     * @return the data, or {@code null} for an item that is complete as it is
     */
    @Nullable
    @Contract(pure = true)
    public String data() {
        return this.data;
    }

    /**
     * Returns the changes at other places of the file.
     *
     * @return the immutable edits in the order of their places, empty when none were set
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<TextReplacement> additionalEdits() {
        return this.additionalEdits;
    }

    /**
     * Reports whether resolving the item supplies its additional edits.
     *
     * @return whether {@link #withLazyEdits(boolean)} marked the item
     */
    @Contract(pure = true)
    public boolean lazyEdits() {
        return this.lazyEdits;
    }

    /**
     * Returns the place where the caret stands after the item was accepted.
     *
     * @return the offset in {@link #insertText()}, or {@code null} for the end of the text
     */
    @Nullable
    @Contract(pure = true)
    public Integer caret() {
        return this.caret;
    }

    /**
     * Compares all parts of the item.
     *
     * @param object the value to compare
     * @return whether every part is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof CompletionItem other
                && this.kind == other.kind
                && this.deprecated == other.deprecated
                && this.preselected == other.preselected
                && this.lazyEdits == other.lazyEdits
                && this.label.equals(other.label)
                && this.insertText.equals(other.insertText)
                && this.filterText.equals(other.filterText)
                && Objects.equals(this.detail, other.detail)
                && Objects.equals(this.documentation, other.documentation)
                && Objects.equals(this.edit, other.edit)
                && Objects.equals(this.data, other.data)
                && Objects.equals(this.caret, other.caret)
                && this.additionalEdits.equals(other.additionalEdits));
    }

    /**
     * Hashes all parts of the item.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = 31 * this.label.hashCode() + this.kind.ordinal();
        result = 31 * result + Objects.hashCode(this.detail);
        result = 31 * result + this.insertText.hashCode();
        result = 31 * result + this.filterText.hashCode();
        result = 31 * result + Objects.hashCode(this.edit);
        result = 31 * result + Objects.hashCode(this.documentation);
        result = 31 * result + Objects.hashCode(this.data);
        result = 31 * result + this.additionalEdits.hashCode();
        result = 31 * result + Boolean.hashCode(this.lazyEdits);
        result = 31 * result + (this.caret == null ? -1 : this.caret);
        return (31 * result + Boolean.hashCode(this.deprecated)) * 31 + Boolean.hashCode(this.preselected);
    }

    /**
     * Returns the label and the kind only, because the other parts may hold text of the user.
     *
     * @return a description with at most 64 characters of the label
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final String rendered = this.label.length() <= MAX_RENDERED_LABEL_LENGTH
                ? this.label : this.label.substring(0, MAX_RENDERED_LABEL_LENGTH);
        return "CompletionItem[label=" + rendered + ", kind=" + this.kind + "]";
    }
}
