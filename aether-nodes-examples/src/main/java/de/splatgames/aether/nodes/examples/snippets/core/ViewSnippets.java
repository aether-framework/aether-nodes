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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewPtr;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Supplies complete typed syntax-view examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ViewSnippets {

    /**
     * Owns the snippet kinds without global language state.
     */
    @NotNull
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File root kind.
     */
    @NotNull
    private static final SyntaxKind FILE = REGISTRY.register("view", "FILE", KindSpec.node());

    /**
     * Section wrapper kind.
     */
    @NotNull
    private static final SyntaxKind SECTION = REGISTRY.register("view", "SECTION", KindSpec.node());

    /**
     * Header wrapper kind.
     */
    @NotNull
    private static final SyntaxKind HEADER = REGISTRY.register("view", "HEADER", KindSpec.node());

    /**
     * Entry wrapper kind.
     */
    @NotNull
    private static final SyntaxKind ENTRY = REGISTRY.register("view", "ENTRY", KindSpec.node());

    /**
     * Identifier token kind.
     */
    @NotNull
    private static final SyntaxKind IDENT = REGISTRY.register("view", "IDENT", KindSpec.token());

    /**
     * Prevents construction of the snippet container.
     */
    private ViewSnippets() {
    }

    /**
     * Builds the common sectioned file shape used by every snippet.
     *
     * @return a detached tree for {@code serverhostdebug}
     */
    @NotNull
    private static SyntaxTree configTree() {
        final GreenNode header = GreenNode.of(HEADER, List.of(GreenToken.of(IDENT, "server")));
        final GreenNode nestedEntry = GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "host")));
        final GreenNode section = GreenNode.of(SECTION, List.of(header, nestedEntry));
        final GreenNode topLevelEntry = GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "debug")));
        return SyntaxTree.detached(GreenNode.of(FILE, List.of(section, topLevelEntry)));
    }

    // @formatter:off
    // @start region="viewCast"
    /**
     * Wraps a file root and defines a one-line top-level entry accessor.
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
        public static final ViewType<ConfFile> TYPE = ViewType.of(FILE, ConfFile::new);

        /**
         * Requires the file kind.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a file node
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ConfFile {
            AstView.requireKind(syntax, FILE);
        }
    }

    /**
     * Wraps an entry and provides its optional identifier spelling.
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
        public static final ViewType<Entry> TYPE = ViewType.of(ENTRY, Entry::new);

        /**
         * Requires the entry kind.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not an entry node
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            AstView.requireKind(syntax, ENTRY);
        }

        /**
         * Returns the direct identifier spelling.
         *
         * @return the name, or {@code null} when malformed input omitted it
         */
        @Nullable
        public String name() {
            return this.tokenText(IDENT);
        }
    }

    /**
     * Casts a file root and reads its top-level entry.
     *
     * @return the documented entry name
     */
    @NotNull
    public static String viewCast() {
        final ConfFile file = ConfFile.TYPE.require(configTree().root());
        final Entry entry = file.child(Entry.TYPE);
        final String result = entry.tokenText(IDENT);
        // "debug"
        return result;
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="viewChildren"
    /**
     * Wraps a section with one-line typed accessors.
     *
     * @param syntax the wrapped section node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Section(@NotNull SyntaxNode syntax) implements Item {

        /**
         * Descriptor that accepts section nodes and invokes the record constructor.
         */
        @NotNull
        public static final ViewType<Section> TYPE = ViewType.of(SECTION, Section::new);

        /**
         * Requires the section kind.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a section node
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Section {
            AstView.requireKind(syntax, SECTION);
        }

        /**
         * Returns the optional direct header.
         *
         * @return the header, or {@code null} when malformed input omitted it
         */
        @Nullable
        public Header header() {
            return this.child(Header.TYPE);
        }

        /**
         * Returns direct entries in document order.
         *
         * @return a new unmodifiable entry list
         */
        @NotNull
        public @Unmodifiable List<Entry> entries() {
            return this.children(Entry.TYPE);
        }
    }

    /**
     * Reads heterogeneous direct children through their common view type.
     *
     * @return the documented child-kind order
     */
    @NotNull
    public static @Unmodifiable List<String> viewChildren() {
        final ConfFile file = new ConfFile(configTree().root());
        final List<String> result = file.children(Item.TYPE).stream()
                .map(view -> view.kind().name())
                .toList();
        // ["SECTION", "ENTRY"]
        return result;
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="viewUnion"
    /**
     * Represents the closed set of direct file item views.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Item extends AstView permits Section, Entry {

        /**
         * Union descriptor declared on the sealed interface.
         */
        @NotNull
        ViewType<Item> TYPE = ViewType.union(Section.TYPE, Entry.TYPE);
    }

    /**
     * Switches exhaustively over views produced by a union descriptor.
     *
     * @return the documented item descriptions
     */
    @NotNull
    public static @Unmodifiable List<String> viewUnion() {
        final ConfFile file = new ConfFile(configTree().root());
        final List<String> result = file.children(Item.TYPE).stream()
                .map(item -> switch (item) {
                    case Section section -> "section " + section.header().name();
                    case Entry entry -> "entry " + entry.name();
                })
                .toList();
        // ["section server", "entry debug"]
        return result;
    }
    // @end
    // @formatter:on

    /**
     * Captures one typed entry and resolves it in another tree over the same shape.
     *
     * @return the documented resolved entry name
     */
    @NotNull
    public static String viewPointer() {
        // @formatter:off
        // @start region="viewPointer"
        final ConfFile first = new ConfFile(configTree().root());
        final Entry entry = first.child(Entry.TYPE);
        final ViewPtr<Entry> pointer = ViewPtr.of(entry, Entry.TYPE);
        final ConfFile second = new ConfFile(configTree().root());
        final String result = pointer.resolve(second.syntax().tree()).name();
        // "debug"
        return result;
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="viewRequireKind"
    /**
     * Wraps a header and validates its kind in the compact constructor.
     *
     * @param syntax the wrapped header node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Header(@NotNull SyntaxNode syntax) implements AstView {

        /**
         * Descriptor that accepts header nodes and invokes the record constructor.
         */
        @NotNull
        public static final ViewType<Header> TYPE = ViewType.of(HEADER, Header::new);

        /**
         * Requires the header kind.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         * @throws IllegalArgumentException if {@code syntax} is not a header node
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Header {
            AstView.requireKind(syntax, HEADER);
        }

        /**
         * Returns the direct identifier spelling.
         *
         * @return the name, or {@code null} when malformed input omitted it
         */
        @Nullable
        public String name() {
            return this.tokenText(IDENT);
        }
    }

    /**
     * Constructs the validating view record over a matching node.
     */
    public static void viewRequireKind() {
        final SyntaxNode section = configTree().root().child(SECTION);
        new Header(section.child(HEADER));
    }
    // @end
    // @formatter:on
}
