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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Groups immutable typed views over configuration syntax nodes.
 *
 * <p>Every view validates its node kind when constructed. Accessors remain total over recovered syntax: omitted tokens
 * are represented by {@code null}, while file item lists omit recovery nodes and direct tokens. Lists follow source
 * order and are unmodifiable.
 *
 * <h2>Thread safety</h2>
 * Views contain only immutable syntax cursors and are safe for concurrent reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConfViews {

    /**
     * Prevents construction of the view namespace.
     */
    private ConfViews() {
    }

    // @formatter:off
    // @start region="confViews"
    /**
     * Represents the closed set of file item views.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Item extends AstView permits Header, Entry, Directive {

        /**
         * Union descriptor accepting headers, entries and directive lines.
         */
        @NotNull
        ViewType<Item> TYPE = ViewType.union(Header.TYPE, Entry.TYPE, Directive.TYPE);
    }

    /**
     * Wraps a complete configuration file root.
     *
     * @param syntax the wrapped file node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ConfFile(@NotNull SyntaxNode syntax) implements AstView {

        /**
         * Descriptor that accepts file nodes and invokes the record constructor.
         */
        @NotNull
        public static final ViewType<ConfFile> TYPE = ViewType.of(
                ConfKind.KINDS.kind(ConfKind.FILE), ConfFile::new);

        /**
         * Requires the file kind.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a file node
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ConfFile {
            AstView.requireKind(syntax, ConfKind.KINDS.kind(ConfKind.FILE));
        }

        /**
         * Returns direct file items in source order.
         *
         * <p>Recovery nodes, the end token and any other direct syntax are omitted.
         *
         * @return a new unmodifiable list of typed items
         */
        @NotNull
        public @Unmodifiable List<Item> items() {
            return this.children(Item.TYPE);
        }
    }

    /**
     * Wraps a section header.
     *
     * @param syntax the wrapped header node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Header(@NotNull SyntaxNode syntax) implements Item {

        /**
         * Descriptor that accepts header nodes and invokes the record constructor.
         */
        @NotNull
        public static final ViewType<Header> TYPE = ViewType.of(
                ConfKind.KINDS.kind(ConfKind.HEADER), Header::new);

        /**
         * Requires the header kind.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a header node
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Header {
            AstView.requireKind(syntax, ConfKind.KINDS.kind(ConfKind.HEADER));
        }

        /**
         * Returns the direct section-name token.
         *
         * @return the name token, or {@code null} when malformed input omitted it
         */
        @Nullable
        public SyntaxToken name() {
            return this.token(ConfKind.KINDS.kind(ConfKind.KEY));
        }
    }

    /**
     * Wraps a key/value entry.
     *
     * @param syntax the wrapped entry node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull SyntaxNode syntax) implements Item {

        /**
         * Descriptor that accepts entry nodes and invokes the record constructor.
         */
        @NotNull
        public static final ViewType<Entry> TYPE = ViewType.of(
                ConfKind.KINDS.kind(ConfKind.ENTRY), Entry::new);

        /**
         * Requires the entry kind.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not an entry node
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            AstView.requireKind(syntax, ConfKind.KINDS.kind(ConfKind.ENTRY));
        }

        /**
         * Returns the direct entry-name token.
         *
         * @return the key token, or {@code null} when malformed input omitted it
         */
        @Nullable
        public SyntaxToken key() {
            return this.token(ConfKind.KINDS.kind(ConfKind.KEY));
        }

        /**
         * Returns the direct assignment token.
         *
         * @return the equals token, or {@code null} when malformed input omitted it
         */
        @Nullable
        public SyntaxToken assign() {
            return this.token(ConfKind.KINDS.kind(ConfKind.EQ));
        }

        /**
         * Returns the direct non-empty value token.
         *
         * @return the value token, or {@code null} for an empty or malformed entry value
         */
        @Nullable
        public SyntaxToken value() {
            return this.token(ConfKind.KINDS.kind(ConfKind.VALUE_TEXT));
        }
    }
    // @end
    // @formatter:on

    /**
     * Wraps a physical directive item.
     *
     * @param syntax the wrapped directive-line node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Directive(@NotNull SyntaxNode syntax) implements Item {

        /**
         * Descriptor that accepts directive-line nodes and invokes the record constructor.
         */
        @NotNull
        public static final ViewType<Directive> TYPE = ViewType.of(
                ConfKind.KINDS.kind(ConfKind.DIRECTIVE_LINE), Directive::new);

        /**
         * Requires the directive-line kind.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a directive-line node
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Directive {
            AstView.requireKind(syntax, ConfKind.KINDS.kind(ConfKind.DIRECTIVE_LINE));
        }

        /**
         * Returns the direct directive token.
         *
         * @return the token, or {@code null} for a synthetic malformed view
         */
        @Nullable
        public SyntaxToken token() {
            return this.token(ConfKind.KINDS.kind(ConfKind.DIRECTIVE));
        }

        // @formatter:off
        // @start region="confDirectiveStartsLine"
        /**
         * Reports whether the directive is the first significant token on its physical line.
         *
         * <p>Horizontal indentation and comments on preceding lines are trivia and do not change the result. A view
         * with no directive token returns {@code false}.
         *
         * @return {@code true} exactly when no significant token precedes the directive on its line
         */
        public boolean startsLine() {
            final SyntaxToken token = this.token();
            if (token == null) {
                return false;
            }
            final SyntaxToken previous = token.previousToken();
            if (previous == null) {
                return true;
            }
            for (final SyntaxTrivia trivia : token.leadingTrivia()) {
                if (trivia.kind().equals(ConfKind.KINDS.kind(ConfKind.NEWLINE))) {
                    return true;
                }
            }
            for (final SyntaxTrivia trivia : previous.trailingTrivia()) {
                if (trivia.kind().equals(ConfKind.KINDS.kind(ConfKind.NEWLINE))) {
                    return true;
                }
            }
            return false;
        }
        // @end
        // @formatter:on
    }
}
