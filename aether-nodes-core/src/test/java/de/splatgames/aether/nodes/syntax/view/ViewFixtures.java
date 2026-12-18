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

package de.splatgames.aether.nodes.syntax.view;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenCache;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Supplies canonical typed-view kinds, records and syntax trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ViewFixtures {

    /**
     * Owns every primary fixture kind.
     */
    @NotNull
    static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File root kind.
     */
    @NotNull
    static final SyntaxKind FILE = REGISTRY.register("test", "FILE", KindSpec.node());

    /**
     * Section wrapper kind.
     */
    @NotNull
    static final SyntaxKind SECTION = REGISTRY.register("test", "SECTION", KindSpec.node());

    /**
     * Header wrapper kind.
     */
    @NotNull
    static final SyntaxKind HEADER = REGISTRY.register("test", "HEADER", KindSpec.node());

    /**
     * Entry wrapper kind.
     */
    @NotNull
    static final SyntaxKind ENTRY = REGISTRY.register("test", "ENTRY", KindSpec.node());

    /**
     * Generic deep-tree wrapper kind.
     */
    @NotNull
    static final SyntaxKind LIST = REGISTRY.register("test", "LIST", KindSpec.node());

    /**
     * Error-node kind used by malformed and zero-width fixtures.
     */
    @NotNull
    static final SyntaxKind ERROR_NODE = REGISTRY.register("test", "ERROR_NODE", KindSpec.errorNode());

    /**
     * Identifier token kind.
     */
    @NotNull
    static final SyntaxKind IDENT = REGISTRY.register("test", "IDENT", KindSpec.token());

    /**
     * Equals-sign token kind.
     */
    @NotNull
    static final SyntaxKind EQ = REGISTRY.register("test", "EQ", KindSpec.fixed("="));

    /**
     * Integer token kind.
     */
    @NotNull
    static final SyntaxKind INT = REGISTRY.register("test", "INT", KindSpec.token());

    /**
     * End-of-file token kind.
     */
    @NotNull
    static final SyntaxKind EOF = REGISTRY.register("test", "EOF", KindSpec.eof());

    /**
     * Whitespace trivia kind.
     */
    @NotNull
    static final SyntaxKind WHITESPACE = REGISTRY.register("test", "WHITESPACE", KindSpec.trivia());

    /**
     * Owns a colliding id-zero node kind.
     */
    @NotNull
    static final KindRegistry OTHER_REGISTRY = KindRegistry.create();

    /**
     * Node kind whose id collides with {@link #FILE} in another registry.
     */
    @NotNull
    static final SyntaxKind OTHER_FILE = OTHER_REGISTRY.register("other", "FILE", KindSpec.node());

    /**
     * Prevents construction of the fixture container.
     */
    private ViewFixtures() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds a sectioned configuration with boundary and internal trivia.
     *
     * @return a detached tree for {@code server host = 1\ndebug}
     */
    @NotNull
    static SyntaxTree config() {
        final GreenCache cache = GreenCache.create();
        final GreenTrivia space = new GreenTrivia(WHITESPACE, " ");
        final GreenTrivia newline = new GreenTrivia(WHITESPACE, "\n");

        final GreenToken server = cache.token(IDENT, "server", List.of(), List.of(space));
        final GreenNode header = cache.node(HEADER, List.of(server));
        final GreenToken host = cache.token(IDENT, "host", List.of(), List.of());
        final GreenToken equals = cache.token(EQ, "=", List.of(space), List.of(space));
        final GreenToken one = cache.token(INT, "1", List.of(), List.of());
        final GreenNode nestedEntry = cache.node(ENTRY, List.of(host, equals, one));
        final GreenNode section = cache.node(SECTION, List.of(header, nestedEntry));

        final GreenToken debug = cache.token(IDENT, "debug", List.of(newline), List.of());
        final GreenNode topLevelEntry = cache.node(ENTRY, List.of(debug));
        final GreenToken eof = cache.token(EOF, "", List.of(), List.of());
        return SyntaxTree.detached(cache.node(FILE, List.of(section, topLevelEntry, eof)));
    }

    /**
     * Builds an empty file containing only an end-of-file token.
     *
     * @return a detached zero-width file
     */
    @NotNull
    static SyntaxTree empty() {
        final GreenCache cache = GreenCache.create();
        return SyntaxTree.detached(cache.node(FILE, List.of(cache.token(EOF, "", List.of(), List.of()))));
    }

    /**
     * Builds a token-less list after five UTF-16 code units.
     *
     * @return a detached file whose list child has semantic range {@code [5, 5)}
     */
    @NotNull
    static SyntaxTree tokenlessAtFive() {
        final GreenCache cache = GreenCache.create();
        final GreenToken prefix = cache.token(IDENT, "abcde", List.of(), List.of());
        final GreenNode list = cache.node(LIST, List.of());
        return SyntaxTree.detached(cache.node(FILE, List.of(prefix, list)));
    }

    /**
     * Builds direct section and entry children separated by an unaccepted error node.
     *
     * @return a detached zero-width malformed file
     */
    @NotNull
    static SyntaxTree withErrorNode() {
        final GreenCache cache = GreenCache.create();
        final GreenNode section = cache.node(SECTION, List.of());
        final GreenNode error = cache.node(ERROR_NODE, List.of());
        final GreenNode entry = cache.node(ENTRY, List.of());
        return SyntaxTree.detached(cache.node(FILE, List.of(section, error, entry)));
    }

    /**
     * Builds two repeated interned zero-width error nodes under one parent.
     *
     * @return a detached file whose error cursors differ only by parent index
     */
    @NotNull
    static SyntaxTree repeatedErrors() {
        final GreenCache cache = GreenCache.create();
        final GreenNode error = cache.node(ERROR_NODE, List.of());
        return SyntaxTree.detached(cache.node(FILE, List.of(error, error)));
    }

    /**
     * Builds a wide file of empty entry children.
     *
     * @param count the number of direct entry children
     * @return a detached wide file
     */
    @NotNull
    static SyntaxTree wide(final int count) {
        final GreenCache cache = GreenCache.create();
        final GreenNode entry = cache.node(ENTRY, List.of());
        final List<GreenElement> children = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            children.add(entry);
        }
        return SyntaxTree.detached(cache.node(FILE, children));
    }

    /**
     * Wraps one entry token in a left-deep list chain.
     *
     * @param depth the number of list wrappers
     * @return a detached deep tree whose innermost node is an entry
     */
    @NotNull
    static SyntaxTree deepChain(final int depth) {
        final GreenCache cache = GreenCache.create();
        GreenElement element = cache.node(ENTRY, List.of(cache.token(IDENT, "x", List.of(), List.of())));
        for (int level = 0; level < depth; level++) {
            element = cache.node(LIST, List.of(element));
        }
        return SyntaxTree.detached((GreenNode) element);
    }

    /**
     * Builds a node in the second registry whose id collides with the primary file kind.
     *
     * @return the colliding foreign-registry root
     */
    @NotNull
    static SyntaxNode foreignRoot() {
        return SyntaxTree.detached(GreenNode.of(OTHER_FILE, List.of())).root();
    }

    /**
     * Provides a typed file root.
     *
     * @param syntax the file node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ConfFile(@NotNull SyntaxNode syntax) implements AstView {

        /**
         * Descriptor for configuration files.
         */
        @NotNull
        static final ViewType<ConfFile> TYPE = ViewType.of(FILE, ConfFile::new);

        /**
         * Requires a file node.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a file node
         */
        @SuppressWarnings("RequireJavadocComplete")
        ConfFile {
            AstView.requireKind(syntax, FILE);
        }
    }

    /**
     * Provides a typed section node and one union alternative.
     *
     * @param syntax the section node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Section(@NotNull SyntaxNode syntax) implements Item {

        /**
         * Descriptor for sections.
         */
        @NotNull
        static final ViewType<Section> TYPE = ViewType.of(SECTION, Section::new);

        /**
         * Requires a section node.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a section node
         */
        @SuppressWarnings("RequireJavadocComplete")
        Section {
            AstView.requireKind(syntax, SECTION);
        }
    }

    /**
     * Provides a typed header node.
     *
     * @param syntax the header node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Header(@NotNull SyntaxNode syntax) implements AstView {

        /**
         * Descriptor for headers.
         */
        @NotNull
        static final ViewType<Header> TYPE = ViewType.of(HEADER, Header::new);

        /**
         * Requires a header node.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a header node
         */
        @SuppressWarnings("RequireJavadocComplete")
        Header {
            AstView.requireKind(syntax, HEADER);
        }
    }

    /**
     * Provides a typed entry node and one union alternative.
     *
     * @param syntax the entry node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull SyntaxNode syntax) implements Item {

        /**
         * Descriptor for entries.
         */
        @NotNull
        static final ViewType<Entry> TYPE = ViewType.of(ENTRY, Entry::new);

        /**
         * Requires an entry node.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not an entry node
         */
        @SuppressWarnings("RequireJavadocComplete")
        Entry {
            AstView.requireKind(syntax, ENTRY);
        }
    }

    /**
     * Represents direct file items with a closed view union.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Item extends AstView permits Section, Entry {

        /**
         * Descriptor combining every permitted item leaf.
         */
        @NotNull
        ViewType<Item> TYPE = ViewType.union(Section.TYPE, Entry.TYPE);
    }

    /**
     * Provides a typed error node for equality checks.
     *
     * @param syntax the error node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ErrorView(@NotNull SyntaxNode syntax) implements AstView {

        /**
         * Descriptor for fixture error nodes.
         */
        @NotNull
        static final ViewType<ErrorView> TYPE = ViewType.of(ERROR_NODE, ErrorView::new);

        /**
         * Requires an error node.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not an error node
         */
        @SuppressWarnings("RequireJavadocComplete")
        ErrorView {
            AstView.requireKind(syntax, ERROR_NODE);
        }
    }
}
