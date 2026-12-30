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
package de.splatgames.aether.nodes.lsp.protocol.completion;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Represents one proposal of a completion list in the shape of LSP {@code CompletionItem}.
 *
 * <h2>What accepting an item writes</h2>
 * The edit names the text and the range it replaces. An item may also carry an insert range. It then takes the
 * protocol's {@code InsertReplaceEdit} shape: the range of the edit is what the client replaces when the user asks to
 * overwrite the word, and the insert range, which ends at the caret, is what it replaces when the user asks to insert.
 * Additional edits change other places of the same document, for example its imports. The text of the edit is written
 * as it is, unless {@link #snippet()} says that it is a snippet, which can place the caret.
 *
 * <h2>What is not represented</h2>
 * {@code insertText}, commit characters, commands and label details are outside the represented basis. Documentation is
 * supported as {@link LspMarkupContent} only; its plain string form fails decoding. Unknown members are ignored. Absent
 * members, empty lists and false flags are omitted on the wire.
 *
 * <h2>Thread safety and performance</h2>
 * Built values are immutable and thread-safe; builders are mutable and not thread-safe. Codec work is linear in the
 * text of the item, and the description leaves out documentation, edits and data.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LspCompletionList
 */
public final class LspCompletionItem {

    /**
     * Tag of an item that should no longer be used.
     */
    public static final int TAG_DEPRECATED = 1;

    /**
     * Largest kind of the closed {@code CompletionItemKind} set.
     */
    public static final int MAX_KIND = 25;

    /**
     * Largest value of the closed {@code InsertTextFormat} set, which marks a snippet; plain text is {@code 1}.
     */
    private static final int SNIPPET_FORMAT = 2;

    /**
     * Value of the closed {@code InsertTextMode} set for text that the client does not indent.
     */
    private static final int AS_IS_MODE = 1;

    /**
     * Largest value of the closed {@code InsertTextMode} set, for text that the client indents.
     */
    private static final int ADJUST_MODE = 2;

    /**
     * Codec for one closed item tag.
     */
    @NotNull
    private static final JsonCodec<Integer> TAG = Wire.codec("CompletionItemTag", JsonCodecs.INT::encode,
            value -> Wire.intIn(value, TAG_DEPRECATED, TAG_DEPRECATED, "CompletionItemTag"));

    /**
     * Codec for an ordered list of item tags.
     */
    @NotNull
    private static final JsonCodec<List<Integer>> TAGS = JsonCodecs.listOf(TAG);

    /**
     * Codec for an ordered list of additional edits.
     */
    @NotNull
    private static final JsonCodec<List<LspTextEdit>> EDITS = JsonCodecs.listOf(LspTextEdit.CODEC);

    /**
     * Codec for the represented members in protocol order.
     */
    @NotNull
    public static final JsonCodec<LspCompletionItem> CODEC =
            Wire.codec("LspCompletionItem", LspCompletionItem::encode, LspCompletionItem::decode);

    /**
     * Text shown in the list.
     */
    @NotNull
    private final String label;

    /**
     * Optional closed item kind in {@code 1..25}.
     */
    @Nullable
    private final Integer kind;

    /**
     * Immutable closed item tags.
     */
    @NotNull
    private final List<Integer> tags;

    /**
     * Optional short addition such as a type.
     */
    @Nullable
    private final String detail;

    /**
     * Optional documentation.
     */
    @Nullable
    private final LspMarkupContent documentation;

    /**
     * Older spelling of the deprecated tag.
     */
    private final boolean deprecated;

    /**
     * Whether the client selects the item when it opens the list.
     */
    private final boolean preselect;

    /**
     * Optional text the client sorts by.
     */
    @Nullable
    private final String sortText;

    /**
     * Optional text the client filters by.
     */
    @Nullable
    private final String filterText;

    /**
     * Whether the text of the edit is a snippet.
     */
    private final boolean snippet;

    /**
     * Whether the client leaves the white space of the text alone.
     */
    private final boolean asIs;

    /**
     * Optional edit; its range is the replace range when an insert range is present.
     */
    @Nullable
    private final LspTextEdit textEdit;

    /**
     * Optional insert range of the edit.
     */
    @Nullable
    private final LspRange insertRange;

    /**
     * Immutable edits at other places of the document.
     */
    @NotNull
    private final List<LspTextEdit> additionalTextEdits;

    /**
     * Optional value the client sends back when it resolves the item.
     */
    @Nullable
    private final JsonValue data;

    /**
     * Copies the validated state of a builder.
     *
     * @param builder source builder
     */
    private LspCompletionItem(@NotNull final Builder builder) {
        this.label = builder.label;
        this.kind = builder.kind;
        this.tags = builder.tags;
        this.detail = builder.detail;
        this.documentation = builder.documentation;
        this.deprecated = builder.deprecated;
        this.preselect = builder.preselect;
        this.sortText = builder.sortText;
        this.filterText = builder.filterText;
        this.snippet = builder.snippet;
        this.asIs = builder.asIs;
        this.textEdit = builder.textEdit;
        this.insertRange = builder.insertRange;
        this.additionalTextEdits = builder.additionalTextEdits;
        this.data = builder.data;
    }

    /**
     * Starts an item with its only required member.
     *
     * @param label text shown in the list
     * @return a new builder
     * @throws NullPointerException if {@code label} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final String label) {
        return new Builder(Objects.requireNonNull(label, "label"));
    }

    /**
     * Returns the text shown in the list.
     *
     * @return the label
     */
    @NotNull
    @Contract(pure = true)
    public String label() {
        return this.label;
    }

    /**
     * Returns the closed item kind.
     *
     * @return kind in {@code 1..25}, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Integer kind() {
        return this.kind;
    }

    /**
     * Returns the closed item tags.
     *
     * @return immutable tags in order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Integer> tags() {
        return this.tags;
    }

    /**
     * Returns the short addition such as a type.
     *
     * @return the detail, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String detail() {
        return this.detail;
    }

    /**
     * Returns the documentation.
     *
     * @return the documentation, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public LspMarkupContent documentation() {
        return this.documentation;
    }

    /**
     * Reports the older spelling of {@link #TAG_DEPRECATED}.
     *
     * @return whether the older deprecation flag is set
     */
    @Contract(pure = true)
    public boolean deprecated() {
        return this.deprecated;
    }

    /**
     * Reports whether the client selects the item when it opens the list.
     *
     * @return whether the item is preselected
     */
    @Contract(pure = true)
    public boolean preselect() {
        return this.preselect;
    }

    /**
     * Returns the text the client sorts by.
     *
     * @return the sort text, or {@code null} for the label
     */
    @Nullable
    @Contract(pure = true)
    public String sortText() {
        return this.sortText;
    }

    /**
     * Returns the text the client filters by.
     *
     * @return the filter text, or {@code null} for the label
     */
    @Nullable
    @Contract(pure = true)
    public String filterText() {
        return this.filterText;
    }

    /**
     * Reports whether the text of the edit is a snippet in the syntax of the protocol.
     *
     * @return whether the wire value has {@code insertTextFormat} 2; {@code false} means plain text
     */
    @Contract(pure = true)
    public boolean snippet() {
        return this.snippet;
    }

    /**
     * Reports whether the client must not adjust the indentation of the text to the line of the caret.
     *
     * @return whether the wire value has {@code insertTextMode} 1; {@code false} leaves the decision to the client
     */
    @Contract(pure = true)
    public boolean asIs() {
        return this.asIs;
    }

    /**
     * Returns the edit that accepting the item applies.
     *
     * @return the edit, or {@code null}; its range is the replace range when there is an {@link #insertRange()}
     */
    @Nullable
    @Contract(pure = true)
    public LspTextEdit textEdit() {
        return this.textEdit;
    }

    /**
     * Returns the range that the edit replaces when the user inserts instead of overwriting.
     *
     * @return the insert range, or {@code null} for an edit with one range or no edit
     */
    @Nullable
    @Contract(pure = true)
    public LspRange insertRange() {
        return this.insertRange;
    }

    /**
     * Returns the edits at other places of the document.
     *
     * @return immutable edits in order, empty when there are none
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<LspTextEdit> additionalTextEdits() {
        return this.additionalTextEdits;
    }

    /**
     * Returns the value the client sends back when it resolves the item.
     *
     * @return the data, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public JsonValue data() {
        return this.data;
    }

    /**
     * Compares all represented members.
     *
     * @param other candidate value
     * @return whether both items have equal members
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof LspCompletionItem item
                && this.deprecated == item.deprecated
                && this.preselect == item.preselect
                && this.snippet == item.snippet
                && this.asIs == item.asIs
                && this.label.equals(item.label)
                && Objects.equals(this.kind, item.kind)
                && this.tags.equals(item.tags)
                && Objects.equals(this.detail, item.detail)
                && Objects.equals(this.documentation, item.documentation)
                && Objects.equals(this.sortText, item.sortText)
                && Objects.equals(this.filterText, item.filterText)
                && Objects.equals(this.textEdit, item.textEdit)
                && Objects.equals(this.insertRange, item.insertRange)
                && this.additionalTextEdits.equals(item.additionalTextEdits)
                && Objects.equals(this.data, item.data);
    }

    /**
     * Returns a hash of all represented members that is the same in every process.
     *
     * @return deterministic hash
     */
    @Override
    public int hashCode() {
        return 31 * Objects.hash(this.label, this.kind, this.tags, this.detail, this.documentation, this.deprecated,
                this.preselect, this.sortText, this.filterText, this.snippet, this.asIs, this.textEdit,
                this.insertRange, this.additionalTextEdits)
                + Wire.hash(this.data);
    }

    /**
     * Reports the bounded label and the kind, and leaves out everything that may hold text of the user.
     *
     * @return bounded item summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspCompletionItem[label=" + Texts.text(this.label) + ", kind=" + this.kind + ']';
    }

    /**
     * Encodes the represented members in protocol order.
     *
     * @param value completion item
     * @return JSON object
     */
    @NotNull
    private static JsonValue encode(@NotNull final LspCompletionItem value) {
        final JsonObject.Builder result = JsonObject.builder()
                .put("label", value.label)
                .putIfNotNull("kind", value.kind, JsonCodecs.INT);
        if (!value.tags.isEmpty()) {
            result.put("tags", value.tags, TAGS);
        }
        result.putIfNotNull("detail", value.detail, JsonCodecs.STRING)
                .putIfNotNull("documentation", value.documentation, LspMarkupContent.CODEC);
        if (value.deprecated) {
            result.put("deprecated", true);
        }
        if (value.preselect) {
            result.put("preselect", true);
        }
        result.putIfNotNull("sortText", value.sortText, JsonCodecs.STRING)
                .putIfNotNull("filterText", value.filterText, JsonCodecs.STRING);
        if (value.snippet) {
            result.put("insertTextFormat", SNIPPET_FORMAT);
        }
        if (value.asIs) {
            result.put("insertTextMode", AS_IS_MODE);
        }
        if (value.textEdit != null) {
            result.put("textEdit", value.insertRange == null
                    ? LspTextEdit.CODEC.encode(value.textEdit)
                    : encodeInsertReplace(value.textEdit, value.insertRange));
        }
        if (!value.additionalTextEdits.isEmpty()) {
            result.put("additionalTextEdits", value.additionalTextEdits, EDITS);
        }
        return result.putIfNotNull("data", value.data, JsonCodecs.RAW).build();
    }

    /**
     * Encodes an edit with two ranges.
     *
     * @param edit new text and replace range
     * @param insertRange insert range
     * @return JSON object in the {@code InsertReplaceEdit} shape
     */
    @NotNull
    private static JsonObject encodeInsertReplace(@NotNull final LspTextEdit edit,
            @NotNull final LspRange insertRange) {
        return JsonObject.builder()
                .put("newText", edit.newText())
                .put("insert", insertRange, LspRange.CODEC)
                .put("replace", edit.range(), LspRange.CODEC)
                .build();
    }

    /**
     * Decodes the represented members.
     *
     * @param json candidate JSON value
     * @return decoded completion item
     */
    @NotNull
    private static LspCompletionItem decode(@NotNull final JsonValue json) {
        final JsonObject object = JsonFields.requireObject(json);
        final Builder result = builder(JsonFields.require(object, "label", JsonCodecs.STRING))
                .kind(Wire.findIntIn(object, "kind", 1, MAX_KIND, "CompletionItemKind"))
                .tags(JsonFields.findOr(object, "tags", TAGS, List.of()))
                .detail(JsonFields.find(object, "detail", JsonCodecs.STRING))
                .documentation(JsonFields.find(object, "documentation", LspMarkupContent.CODEC))
                .deprecated(JsonFields.findOr(object, "deprecated", JsonCodecs.BOOLEAN, false))
                .preselect(JsonFields.findOr(object, "preselect", JsonCodecs.BOOLEAN, false))
                .sortText(JsonFields.find(object, "sortText", JsonCodecs.STRING))
                .filterText(JsonFields.find(object, "filterText", JsonCodecs.STRING))
                .additionalTextEdits(JsonFields.findOr(object, "additionalTextEdits", EDITS, List.of()))
                .data(object.find("data"));
        final Integer format = Wire.findIntIn(object, "insertTextFormat", 1, SNIPPET_FORMAT, "InsertTextFormat");
        result.snippet(format != null && format == SNIPPET_FORMAT);
        final Integer mode = Wire.findIntIn(object, "insertTextMode", AS_IS_MODE, ADJUST_MODE, "InsertTextMode");
        result.asIs(mode != null && mode == AS_IS_MODE);
        final JsonObject edit = JsonFields.find(object, "textEdit", Wire.OBJECT_CODEC);
        if (edit != null) {
            try {
                decodeEdit(edit, result);
            } catch (final JsonDecodeException failure) {
                throw failure.within("textEdit");
            }
        }
        return result.build();
    }

    /**
     * Decodes either edit shape into a builder.
     *
     * @param edit candidate edit
     * @param result receiving builder
     * @throws JsonDecodeException if the edit has neither shape
     */
    private static void decodeEdit(@NotNull final JsonObject edit, @NotNull final Builder result) {
        if (!edit.has("insert") && !edit.has("replace")) {
            result.textEdit(LspTextEdit.CODEC.decode(edit));
            return;
        }
        final LspRange replace = JsonFields.require(edit, "replace", LspRange.CODEC);
        result.textEdit(new LspTextEdit(replace, JsonFields.require(edit, "newText", JsonCodecs.STRING)),
                JsonFields.require(edit, "insert", LspRange.CODEC));
    }

    /**
     * Mutable builder for immutable completion items.
     *
     * <p>Every setter replaces the previous value, and each {@link #build()} takes the state at that time.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class Builder {

        /**
         * Text shown in the list.
         */
        @NotNull
        private final String label;

        /**
         * Optional closed item kind.
         */
        @Nullable
        private Integer kind;

        /**
         * Immutable item tags.
         */
        @NotNull
        private List<Integer> tags = List.of();

        /**
         * Optional short addition.
         */
        @Nullable
        private String detail;

        /**
         * Optional documentation.
         */
        @Nullable
        private LspMarkupContent documentation;

        /**
         * Older deprecation flag.
         */
        private boolean deprecated;

        /**
         * Preselection flag.
         */
        private boolean preselect;

        /**
         * Optional sort text.
         */
        @Nullable
        private String sortText;

        /**
         * Optional filter text.
         */
        @Nullable
        private String filterText;

        /**
         * Snippet flag.
         */
        private boolean snippet;

        /**
         * Whether the client leaves the white space of the text alone.
         */
        private boolean asIs;

        /**
         * Optional edit.
         */
        @Nullable
        private LspTextEdit textEdit;

        /**
         * Optional insert range of the edit.
         */
        @Nullable
        private LspRange insertRange;

        /**
         * Immutable edits at other places of the document.
         */
        @NotNull
        private List<LspTextEdit> additionalTextEdits = List.of();

        /**
         * Optional resolve data.
         */
        @Nullable
        private JsonValue data;

        /**
         * Starts with the required label.
         *
         * @param label text shown in the list
         */
        private Builder(@NotNull final String label) {
            this.label = label;
        }

        /**
         * Sets the item kind.
         *
         * @param kind closed kind in {@code 1..25}, or {@code null} for none
         * @return this builder
         * @throws IllegalArgumentException if {@code kind} is outside its closed range
         */
        @NotNull
        @Contract("_ -> this")
        public Builder kind(@Nullable @Range(from = 1, to = MAX_KIND) final Integer kind) {
            if (kind != null && (kind < 1 || kind > MAX_KIND)) {
                throw new IllegalArgumentException("kind must be in [1, " + MAX_KIND + "]: " + kind);
            }
            this.kind = kind;
            return this;
        }

        /**
         * Copies and sets the item tags.
         *
         * @param tags closed tags; the only one is {@link LspCompletionItem#TAG_DEPRECATED}
         * @return this builder
         * @throws NullPointerException if the list or a tag is {@code null}
         * @throws IllegalArgumentException if a tag is outside the closed set
         */
        @NotNull
        @Contract("_ -> this")
        public Builder tags(@NotNull final List<Integer> tags) {
            final List<Integer> copy = List.copyOf(Objects.requireNonNull(tags, "tags"));
            for (final int tag : copy) {
                if (tag != TAG_DEPRECATED) {
                    throw new IllegalArgumentException("tag must be 1: " + tag);
                }
            }
            this.tags = copy;
            return this;
        }

        /**
         * Sets the short addition.
         *
         * @param detail short addition, or {@code null} for none
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder detail(@Nullable final String detail) {
            this.detail = detail;
            return this;
        }

        /**
         * Sets the documentation.
         *
         * @param documentation documentation, or {@code null} for none
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder documentation(@Nullable final LspMarkupContent documentation) {
            this.documentation = documentation;
            return this;
        }

        /**
         * Sets the older spelling of the deprecated tag.
         *
         * @param deprecated whether the flag is set
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder deprecated(final boolean deprecated) {
            this.deprecated = deprecated;
            return this;
        }

        /**
         * Sets whether the client selects the item when it opens the list.
         *
         * @param preselect whether the flag is set
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder preselect(final boolean preselect) {
            this.preselect = preselect;
            return this;
        }

        /**
         * Sets the text the client sorts by.
         *
         * @param sortText sort text, or {@code null} for the label
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder sortText(@Nullable final String sortText) {
            this.sortText = sortText;
            return this;
        }

        /**
         * Sets the text the client filters by.
         *
         * @param filterText filter text, or {@code null} for the label
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder filterText(@Nullable final String filterText) {
            this.filterText = filterText;
            return this;
        }

        /**
         * Sets whether the text of the edit is a snippet.
         *
         * <p>In a snippet, the dollar sign, the closing brace and the backslash have to be escaped with a backslash;
         * this is not checked here.
         *
         * @param snippet whether the flag is set
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder snippet(final boolean snippet) {
            this.snippet = snippet;
            return this;
        }

        /**
         * Sets whether the client must not adjust the indentation of the text.
         *
         * <p>Send this only to a client that lists the mode in its {@code insertTextModeSupport}.
         *
         * @param asIs whether the flag is set
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder asIs(final boolean asIs) {
            this.asIs = asIs;
            return this;
        }

        /**
         * Sets an edit with one range.
         *
         * @param edit new text and the range it replaces
         * @return this builder
         * @throws NullPointerException if {@code edit} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder textEdit(@NotNull final LspTextEdit edit) {
            this.textEdit = Objects.requireNonNull(edit, "edit");
            this.insertRange = null;
            return this;
        }

        /**
         * Sets an edit with separate ranges for overwriting and inserting.
         *
         * <p>The protocol requires the insert range to be a beginning of the replace range; this is not checked here.
         *
         * @param edit new text and the range it replaces when the user overwrites
         * @param insertRange range it replaces when the user inserts
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder textEdit(@NotNull final LspTextEdit edit, @NotNull final LspRange insertRange) {
            this.textEdit = Objects.requireNonNull(edit, "edit");
            this.insertRange = Objects.requireNonNull(insertRange, "insertRange");
            return this;
        }

        /**
         * Copies and sets the edits at other places of the document.
         *
         * <p>The protocol forbids that they overlap each other or the edit of the item; this is not checked here.
         *
         * @param edits edits in order, empty for none
         * @return this builder
         * @throws NullPointerException if the list or an edit is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder additionalTextEdits(@NotNull final List<LspTextEdit> edits) {
            this.additionalTextEdits = List.copyOf(Objects.requireNonNull(edits, "edits"));
            return this;
        }

        /**
         * Sets the value the client sends back when it resolves the item.
         *
         * @param data any JSON value, or {@code null} for none
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder data(@Nullable final JsonValue data) {
            this.data = data;
            return this;
        }

        /**
         * Builds an item from the current state.
         *
         * @return a new immutable item
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public LspCompletionItem build() {
            return new LspCompletionItem(this);
        }
    }
}
