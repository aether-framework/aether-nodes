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
package de.splatgames.aether.nodes.lsp.protocol.symbol;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.internal.Texts;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Represents a hierarchical LSP {@code DocumentSymbol}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=documentSymbolTree :
 * final LspRange range = new LspRange(new LspPosition(0, 0), new LspPosition(0, 4));
 * final LspDocumentSymbol child = LspDocumentSymbol.builder("value", 13, range, range).build();
 * final LspDocumentSymbol root = LspDocumentSymbol.builder("main", 12, range, range)
 *         .children(List.of(child))
 *         .build();
 * return root.name() + ":" + root.children().size() + ":" + root.children().getFirst().name();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Name, closed symbol kind, full range, and selection range are required. Detail is optional. Tags use the closed
 * current {@code SymbolTag} set. Children are ordered and copied. The deprecated boolean member is deliberately omitted
 * in favor of tags. Empty tags and children are omitted on the wire; unknown members are ignored.
 *
 * <h2>Thread safety and performance</h2>
 * Built values are immutable and thread-safe; builders are mutable and not thread-safe. Construction eagerly computes
 * a hash from cached child hashes in time linear in immediate child count. Equality, encoding, and decoding traverse
 * complete trees iteratively, avoiding Java call-stack growth at arbitrary protocol nesting depth. Hashing and
 * descriptions are constant time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LspDocumentSymbol {

    /**
     * Codec for hierarchical symbols with iterative tree handling.
     */
    @NotNull
    public static final JsonCodec<LspDocumentSymbol> CODEC = new Codec();

    /**
     * Codec for one closed symbol tag; {@link LspSymbolInformation} maintains the equivalent flat-form codec.
     */
    @NotNull
    private static final JsonCodec<Integer> TAG =
            Wire.codec("SymbolTag", JsonCodecs.INT::encode, value -> Wire.intIn(value, 1, 1, "SymbolTag"));

    /**
     * Codec for an optional ordered symbol-tag list.
     */
    @NotNull
    private static final JsonCodec<List<Integer>> TAGS = JsonCodecs.listOf(TAG);

    /**
     * Symbol display name.
     */
    @NotNull
    private final String name;

    /**
     * Optional symbol detail.
     */
    @Nullable
    private final String detail;

    /**
     * Closed LSP symbol kind in {@code 1..26}.
     */
    private final int kind;

    /**
     * Immutable closed symbol tags.
     */
    @NotNull
    private final List<Integer> tags;

    /**
     * Full symbol range.
     */
    @NotNull
    private final LspRange range;

    /**
     * Symbol-name selection range.
     */
    @NotNull
    private final LspRange selectionRange;

    /**
     * Immutable ordered child symbols.
     */
    @NotNull
    private final List<LspDocumentSymbol> children;

    /**
     * Eager deterministic tree hash.
     */
    private final int hash;

    /**
     * Copies list state into one immutable symbol and computes its hash from cached child hashes.
     *
     * @param name symbol name
     * @param detail optional detail
     * @param kind closed symbol kind
     * @param tags closed symbol tags
     * @param range full range
     * @param selectionRange selection range
     * @param children ordered child symbols
     * @throws NullPointerException if a required reference or list element is {@code null}
     * @throws IllegalArgumentException if {@code kind} or a tag is outside its closed range
     */
    private LspDocumentSymbol(@NotNull final String name,
            @Nullable final String detail,
            final int kind,
            @NotNull final List<Integer> tags,
            @NotNull final LspRange range,
            @NotNull final LspRange selectionRange,
            @NotNull final List<LspDocumentSymbol> children) {
        this.name = Objects.requireNonNull(name, "name");
        this.detail = detail;
        requireKind(kind);
        this.kind = kind;
        this.tags = copyTags(tags);
        this.range = Objects.requireNonNull(range, "range");
        this.selectionRange = Objects.requireNonNull(selectionRange, "selectionRange");
        this.children = List.copyOf(Objects.requireNonNull(children, "children"));
        int result = this.name.hashCode();
        result = 31 * result + Objects.hashCode(this.detail);
        result = 31 * result + this.kind;
        result = 31 * result + this.tags.hashCode();
        result = 31 * result + this.range.hashCode();
        result = 31 * result + this.selectionRange.hashCode();
        this.hash = 31 * result + this.children.hashCode();
    }

    /**
     * Starts a single-use builder with all required symbol members.
     *
     * @param name symbol name
     * @param kind closed symbol kind in {@code 1..26}
     * @param range full symbol range
     * @param selectionRange symbol-name selection range
     * @return a new builder
     * @throws NullPointerException if a required reference is {@code null}
     * @throws IllegalArgumentException if {@code kind} is outside {@code 1..26}
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static Builder builder(@NotNull final String name,
            @Range(from = 1, to = 26) final int kind,
            @NotNull final LspRange range,
            @NotNull final LspRange selectionRange) {
        return new Builder(name, kind, range, selectionRange);
    }

    /**
     * Returns the symbol display name.
     *
     * @return symbol name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns optional symbol detail.
     *
     * @return detail, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String detail() {
        return this.detail;
    }

    /**
     * Returns the closed LSP symbol kind.
     *
     * @return kind in {@code 1..26}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = 26) int kind() {
        return this.kind;
    }

    /**
     * Returns immutable ordered symbol tags.
     *
     * @return symbol tags
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Integer> tags() {
        return this.tags;
    }

    /**
     * Returns the full symbol range.
     *
     * @return full range
     */
    @NotNull
    @Contract(pure = true)
    public LspRange range() {
        return this.range;
    }

    /**
     * Returns the symbol-name selection range.
     *
     * @return selection range
     */
    @NotNull
    @Contract(pure = true)
    public LspRange selectionRange() {
        return this.selectionRange;
    }

    /**
     * Returns immutable ordered child symbols.
     *
     * @return child symbols
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<LspDocumentSymbol> children() {
        return this.children;
    }

    /**
     * Compares symbol trees iteratively using eager hash fast exits.
     *
     * @param other candidate value
     * @return {@code true} for equal symbol trees
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LspDocumentSymbol candidate) || this.hash != candidate.hash) {
            return false;
        }
        final Deque<SymbolPair> pending = new ArrayDeque<>();
        pending.push(new SymbolPair(this, candidate));
        while (!pending.isEmpty()) {
            final SymbolPair pair = pending.pop();
            final LspDocumentSymbol left = pair.left;
            final LspDocumentSymbol right = pair.right;
            if (left == right) {
                continue;
            }
            if (left.hash != right.hash
                    || left.kind != right.kind
                    || !left.name.equals(right.name)
                    || !Objects.equals(left.detail, right.detail)
                    || !left.tags.equals(right.tags)
                    || !left.range.equals(right.range)
                    || !left.selectionRange.equals(right.selectionRange)
                    || left.children.size() != right.children.size()) {
                return false;
            }
            for (int index = left.children.size() - 1; index >= 0; index--) {
                pending.push(new SymbolPair(left.children.get(index), right.children.get(index)));
            }
        }
        return true;
    }

    /**
     * Returns the eagerly computed deterministic tree hash.
     *
     * @return tree hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Reports bounded name, kind, and immediate child count.
     *
     * @return bounded symbol summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LspDocumentSymbol[name=" + Texts.text(this.name)
                + ", kind=" + this.kind + ", children=" + this.children.size() + ']';
    }

    /**
     * Validates one closed symbol kind.
     *
     * @param kind candidate kind
     * @throws IllegalArgumentException if {@code kind} is outside {@code 1..26}
     */
    private static void requireKind(final int kind) {
        if (kind < 1 || kind > 26) {
            throw new IllegalArgumentException("kind must be in [1, 26]: " + kind);
        }
    }

    /**
     * Copies and validates closed symbol tags; {@link LspSymbolInformation} performs the same validation for flat data.
     *
     * @param tags candidate tags
     * @return immutable validated copy
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if a tag is not {@code 1}
     */
    @NotNull
    private static List<Integer> copyTags(@NotNull final List<Integer> tags) {
        final List<Integer> copy = List.copyOf(Objects.requireNonNull(tags, "tags"));
        for (final int tag : copy) {
            if (tag != 1) {
                throw new IllegalArgumentException("tag must be in [1, 1]: " + tag);
            }
        }
        return copy;
    }

    /**
     * Mutable single-use builder for one immutable document symbol.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Required symbol name.
         */
        @NotNull
        private final String name;

        /**
         * Required closed symbol kind.
         */
        private final int kind;

        /**
         * Required full range.
         */
        @NotNull
        private final LspRange range;

        /**
         * Required selection range.
         */
        @NotNull
        private final LspRange selectionRange;

        /**
         * Optional detail under construction.
         */
        @Nullable
        private String detail;

        /**
         * Copied tags under construction.
         */
        @NotNull
        private List<Integer> tags = List.of();

        /**
         * Copied children under construction.
         */
        @NotNull
        private List<LspDocumentSymbol> children = List.of();

        /**
         * Whether this builder has already produced a value.
         */
        private boolean built;

        /**
         * Captures and validates required symbol state.
         *
         * @param name symbol name
         * @param kind closed symbol kind
         * @param range full range
         * @param selectionRange selection range
         * @throws NullPointerException if a required reference is {@code null}
         * @throws IllegalArgumentException if {@code kind} is outside {@code 1..26}
         */
        private Builder(@NotNull final String name,
                final int kind,
                @NotNull final LspRange range,
                @NotNull final LspRange selectionRange) {
            this.name = Objects.requireNonNull(name, "name");
            requireKind(kind);
            this.kind = kind;
            this.range = Objects.requireNonNull(range, "range");
            this.selectionRange = Objects.requireNonNull(selectionRange, "selectionRange");
        }

        /**
         * Sets optional detail.
         *
         * @param detail optional detail
         * @return this builder
         * @throws IllegalStateException if this builder has already been used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder detail(@Nullable final String detail) {
            this.requireUnused();
            this.detail = detail;
            return this;
        }

        /**
         * Copies and sets closed symbol tags.
         *
         * @param tags symbol tags
         * @return this builder
         * @throws NullPointerException if the list or an element is {@code null}
         * @throws IllegalArgumentException if a tag is not {@code 1}
         * @throws IllegalStateException if this builder has already been used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder tags(@NotNull final List<Integer> tags) {
            this.requireUnused();
            this.tags = copyTags(tags);
            return this;
        }

        /**
         * Copies and sets ordered child symbols.
         *
         * @param children child symbols
         * @return this builder
         * @throws NullPointerException if the list or an element is {@code null}
         * @throws IllegalStateException if this builder has already been used
         */
        @NotNull
        @Contract("_ -> this")
        public Builder children(@NotNull final List<LspDocumentSymbol> children) {
            this.requireUnused();
            this.children = List.copyOf(Objects.requireNonNull(children, "children"));
            return this;
        }

        /**
         * Builds one immutable symbol and consumes this builder.
         *
         * @return newly built symbol
         * @throws IllegalStateException if this builder has already been used
         */
        @NotNull
        @CheckReturnValue
        public LspDocumentSymbol build() {
            this.requireUnused();
            this.built = true;
            return new LspDocumentSymbol(
                    this.name, this.detail, this.kind, this.tags,
                    this.range, this.selectionRange, this.children);
        }

        /**
         * Rejects any operation after a build.
         *
         * @throws IllegalStateException if this builder has already been used
         */
        private void requireUnused() {
            if (this.built) {
                throw new IllegalStateException("builder already used");
            }
        }
    }

    /**
     * Iteratively converts hierarchical symbols to and from JSON trees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Codec implements JsonCodec<LspDocumentSymbol> {

        /**
         * Encodes one complete tree in iterative post-order.
         *
         * @param value root symbol
         * @return recursive JSON object
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Override
        public JsonValue encode(@NotNull final LspDocumentSymbol value) {
            Objects.requireNonNull(value, "value");
            final Deque<EncodeFrame> pending = new ArrayDeque<>();
            pending.push(new EncodeFrame(value));
            while (true) {
                final EncodeFrame frame = pending.peek();
                if (frame.nextChild < frame.symbol.children.size()) {
                    pending.push(new EncodeFrame(frame.symbol.children.get(frame.nextChild++)));
                    continue;
                }
                final JsonObject encoded = encodeNode(frame.symbol, frame.encodedChildren);
                pending.pop();
                if (pending.isEmpty()) {
                    return encoded;
                }
                pending.peek().encodedChildren.add(encoded);
            }
        }

        /**
         * Decodes one complete tree with iterative frames and exact nested error paths.
         *
         * @param json candidate root JSON value
         * @return decoded symbol tree
         * @throws NullPointerException if {@code json} is {@code null}
         * @throws JsonDecodeException if any nested shape or closed value is invalid
         */
        @NotNull
        @Override
        public LspDocumentSymbol decode(@NotNull final JsonValue json) {
            Objects.requireNonNull(json, "json");
            final Deque<DecodeFrame> pending = new ArrayDeque<>();
            pending.addLast(decodeFrame(json, -1));
            while (true) {
                final DecodeFrame frame = pending.peekLast();
                if (frame.nextChild < frame.children.size()) {
                    final int index = frame.nextChild++;
                    try {
                        pending.addLast(decodeFrame(frame.children.get(index), index));
                    } catch (final JsonDecodeException failure) {
                        throw prefix(failure, pending, index);
                    }
                    continue;
                }
                final LspDocumentSymbol symbol = new LspDocumentSymbol(
                        frame.name, frame.detail, frame.kind, frame.tags,
                        frame.range, frame.selectionRange, frame.decodedChildren);
                pending.removeLast();
                if (pending.isEmpty()) {
                    return symbol;
                }
                pending.peekLast().decodedChildren.add(symbol);
            }
        }

        /**
         * Returns the public codec field name.
         *
         * @return stable codec display name
         */
        @NotNull
        @Override
        public String toString() {
            return "LspDocumentSymbol.CODEC";
        }

        /**
         * Encodes one node from already encoded child objects.
         *
         * @param symbol source symbol
         * @param children encoded children
         * @return encoded object
         */
        @NotNull
        private static JsonObject encodeNode(@NotNull final LspDocumentSymbol symbol,
                @NotNull final List<JsonValue> children) {
            final JsonObject.Builder builder = JsonObject.builder()
                    .put("name", symbol.name)
                    .putIfNotNull("detail", symbol.detail, JsonCodecs.STRING)
                    .put("kind", symbol.kind);
            if (!symbol.tags.isEmpty()) {
                builder.put("tags", symbol.tags, TAGS);
            }
            builder.put("range", symbol.range, LspRange.CODEC)
                    .put("selectionRange", symbol.selectionRange, LspRange.CODEC);
            if (!children.isEmpty()) {
                builder.put("children", JsonArray.of(children));
            }
            return builder.build();
        }

        /**
         * Decodes one local object and leaves child values for iterative traversal.
         *
         * @param value candidate node
         * @param enteredIndex index used to enter this frame, or {@code -1} for root
         * @return initialized frame
         * @throws JsonDecodeException if local members are invalid
         */
        @NotNull
        private static DecodeFrame decodeFrame(@NotNull final JsonValue value, final int enteredIndex) {
            final JsonObject object = JsonFields.requireObject(value);
            final String name = JsonFields.require(object, "name", JsonCodecs.STRING);
            final String detail = JsonFields.find(object, "detail", JsonCodecs.STRING);
            final int kind = Wire.requireIntIn(object, "kind", 1, 26, "SymbolKind");
            final List<Integer> tags = JsonFields.findOr(object, "tags", TAGS, List.of());
            final LspRange range = JsonFields.require(object, "range", LspRange.CODEC);
            final LspRange selectionRange = JsonFields.require(object, "selectionRange", LspRange.CODEC);
            final JsonValue childValue = object.find("children");
            final JsonArray children;
            if (childValue == null || childValue == JsonNull.INSTANCE) {
                children = JsonArray.empty();
            } else if (childValue instanceof JsonArray array) {
                children = array;
            } else {
                throw new JsonDecodeException(
                        "expected an array, found " + Wire.kind(childValue)).within("children");
            }
            return new DecodeFrame(
                    name, detail, kind, tags, range, selectionRange, children, enteredIndex);
        }

        /**
         * Prefixes a child failure with the current and ancestor child-array edges.
         *
         * @param failure local child failure
         * @param pending ancestor frames from root through current parent
         * @param childIndex current child index
         * @return prefixed failure
         */
        @NotNull
        private static JsonDecodeException prefix(@NotNull final JsonDecodeException failure,
                @NotNull final Deque<DecodeFrame> pending,
                final int childIndex) {
            JsonDecodeException result = failure.within(Integer.toString(childIndex)).within("children");
            final List<DecodeFrame> ancestors = new ArrayList<>(pending);
            for (int index = ancestors.size() - 1; index > 0; index--) {
                result = result.within(Integer.toString(ancestors.get(index).enteredIndex)).within("children");
            }
            return result;
        }
    }

    /**
     * Mutable post-order encoding frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EncodeFrame {

        /**
         * Symbol being encoded.
         */
        @NotNull
        private final LspDocumentSymbol symbol;

        /**
         * Encoded children accumulated in source order.
         */
        @NotNull
        private final List<JsonValue> encodedChildren;

        /**
         * Index of the next child to visit.
         */
        private int nextChild;

        /**
         * Starts a frame for one symbol.
         *
         * @param symbol symbol to encode
         */
        private EncodeFrame(@NotNull final LspDocumentSymbol symbol) {
            this.symbol = symbol;
            this.encodedChildren = new ArrayList<>(symbol.children.size());
        }
    }

    /**
     * Mutable iterative decoding frame with already decoded local state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DecodeFrame {

        /**
         * Decoded required name.
         */
        @NotNull
        private final String name;

        /**
         * Decoded optional detail.
         */
        @Nullable
        private final String detail;

        /**
         * Decoded closed kind.
         */
        private final int kind;

        /**
         * Decoded closed tags.
         */
        @NotNull
        private final List<Integer> tags;

        /**
         * Decoded full range.
         */
        @NotNull
        private final LspRange range;

        /**
         * Decoded selection range.
         */
        @NotNull
        private final LspRange selectionRange;

        /**
         * Raw child values awaiting traversal.
         */
        @NotNull
        private final JsonArray children;

        /**
         * Decoded child symbols accumulated in source order.
         */
        @NotNull
        private final List<LspDocumentSymbol> decodedChildren;

        /**
         * Index used in the containing child array, or {@code -1} for root.
         */
        private final int enteredIndex;

        /**
         * Index of the next raw child to decode.
         */
        private int nextChild;

        /**
         * Captures validated local state for iterative child traversal.
         *
         * @param name decoded name
         * @param detail decoded optional detail
         * @param kind decoded kind
         * @param tags decoded tags
         * @param range decoded full range
         * @param selectionRange decoded selection range
         * @param children raw children
         * @param enteredIndex containing child index
         */
        private DecodeFrame(@NotNull final String name,
                @Nullable final String detail,
                final int kind,
                @NotNull final List<Integer> tags,
                @NotNull final LspRange range,
                @NotNull final LspRange selectionRange,
                @NotNull final JsonArray children,
                final int enteredIndex) {
            this.name = name;
            this.detail = detail;
            this.kind = kind;
            this.tags = tags;
            this.range = range;
            this.selectionRange = selectionRange;
            this.children = children;
            this.decodedChildren = new ArrayList<>(children.size());
            this.enteredIndex = enteredIndex;
        }
    }

    /**
     * One pending pair for iterative tree equality.
     *
     * @param left left symbol
     * @param right right symbol
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SymbolPair(@NotNull LspDocumentSymbol left, @NotNull LspDocumentSymbol right) {
    }
}
