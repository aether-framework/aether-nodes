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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.NodeFactory;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Marks records produced by replaying the line grammar's concrete-syntax events.
 *
 * <p>The model intentionally keeps only documents, sections and entries. {@link Other} preserves unmodeled node shape
 * during recovery, while {@link Leaf} is an intermediate value used by the factory to carry key, header and value text.
 * Lists are immutable snapshots and entry spans use offsets from the source unit that produced the events.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface LineAst permits LineAst.Document, LineAst.Section, LineAst.Entry, LineAst.Other, LineAst.Leaf {

    /**
     * Stores file items in source order.
     *
     * @param items top-level entries, sections and recovered nodes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Document(@NotNull List<LineAst> items) implements LineAst {

        /**
         * Copies the item list.
         *
         * @throws NullPointerException if {@code items} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Document {
            items = List.copyOf(Objects.requireNonNull(items, "items"));
        }
    }

    /**
     * Stores one named section and its direct entries.
     *
     * @param name the recovered section name, or an empty string when absent
     * @param entries direct entries in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Section(@NotNull String name, @NotNull List<Entry> entries) implements LineAst {

        /**
         * Rejects a null name and copies the entry list.
         *
         * @throws NullPointerException if {@code name}, {@code entries} or an entry is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Section {
            Objects.requireNonNull(name, "name");
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        }
    }

    /**
     * Stores one entry's recovered text and complete source span.
     *
     * @param key the recovered key, or an empty string when absent
     * @param value trimmed value text with interpolation spelling retained
     * @param span the complete entry range in its source unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull String key, @NotNull String value, @NotNull Span span) implements LineAst {

        /**
         * Rejects null entry components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Preserves children of a syntax node not modeled directly by the example AST.
     *
     * @param children retained record children in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Other(@NotNull List<LineAst> children) implements LineAst {

        /**
         * Copies the child list.
         *
         * @throws NullPointerException if {@code children} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Other {
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }
    }

    /**
     * Carries token or collapsed-node text between child and parent factory callbacks.
     *
     * @param kind the key, header or value kind represented by the text
     * @param text the exact or normalized text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Leaf(@NotNull SyntaxKind kind, @NotNull String text) implements LineAst {

        /**
         * Rejects null leaf components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Leaf {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Replays tokens and completed nodes into the compact record family.
     *
     * <p>The complete source is materialized once. Node substrings then use the event offsets, while spans retain the
     * token buffer's source-unit id.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Factory implements NodeFactory<LineAst> {

        /**
         * Complete immutable source contents.
         */
        @NotNull
        private final String source;

        /**
         * Source-unit id shared by all events in the whole-file buffer.
         */
        private final int unitId;

        /**
         * Captures source text and identity from the replayed token buffer.
         *
         * @param tokens the whole-file token buffer
         * @throws NullPointerException if {@code tokens} is {@code null}
         */
        Factory(@NotNull final TokenBuffer tokens) {
            Objects.requireNonNull(tokens, "tokens");
            this.source = tokens.source().asString();
            this.unitId = tokens.unitId(0);
        }

        /**
         * Keeps key tokens for their parent and drops every other token.
         *
         * @param tokens the complete parser token input
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the number of represented raw tokens
         * @return a key leaf, or {@code null} for a dropped token
         * @throws NullPointerException if {@code tokens} or {@code kind} is {@code null}
         */
        @Nullable
        @Override
        public LineAst token(@NotNull final TokenInput tokens, @NotNull final SyntaxKind kind,
                             final int firstIndex, final int count) {
            Objects.requireNonNull(tokens, "tokens");
            Objects.requireNonNull(kind, "kind");
            if (kind.equals(LineKind.KINDS.kind(LineKind.KEY))) {
                return new Leaf(kind, tokens.text(firstIndex));
            }
            return null;
        }

        /**
         * Converts a completed syntax node into one record value.
         *
         * @param kind the completed node kind
         * @param children immutable retained children in source order
         * @param start the inclusive source offset
         * @param end the exclusive source offset
         * @return the record value appended to the parent
         * @throws NullPointerException if {@code kind} or {@code children} is {@code null}
         */
        @NotNull
        @Override
        public LineAst node(@NotNull final SyntaxKind kind,
                            @NotNull @Unmodifiable final List<LineAst> children,
                            final int start, final int end) {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(children, "children");
            return switch (LineKind.KINDS.require(kind)) {
                case VALUE -> new Leaf(kind, this.source.substring(start, end).strip());
                case HEADER -> new Leaf(kind, leafText(children, LineKind.KEY));
                case ENTRY -> new Entry(
                        leafText(children, LineKind.KEY),
                        leafText(children, LineKind.VALUE),
                        Span.of(this.unitId, start, end));
                case SECTION -> new Section(leafText(children, LineKind.HEADER), entries(children));
                case FILE -> new Document(children);
                default -> new Other(children);
            };
        }

        /**
         * Finds the first direct leaf of a requested kind.
         *
         * @param children direct children in source order
         * @param expected requested declaration
         * @return the leaf text, or an empty string when absent
         */
        @NotNull
        private static String leafText(@NotNull final List<LineAst> children, @NotNull final LineKind expected) {
            final SyntaxKind expectedKind = LineKind.KINDS.kind(expected);
            for (final LineAst child : children) {
                if (child instanceof final Leaf leaf && leaf.kind().equals(expectedKind)) {
                    return leaf.text();
                }
            }
            return "";
        }

        /**
         * Filters direct section children to entries without exposing recovery records.
         *
         * @param children direct children in source order
         * @return entries in source order
         */
        @NotNull
        private static List<Entry> entries(@NotNull final List<LineAst> children) {
            final List<Entry> result = new ArrayList<>();
            for (final LineAst child : children) {
                if (child instanceof final Entry entry) {
                    result.add(entry);
                }
            }
            return List.copyOf(result);
        }
    }
}
