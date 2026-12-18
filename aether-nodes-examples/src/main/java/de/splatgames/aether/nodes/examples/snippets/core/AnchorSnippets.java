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
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.anchor.AnchorId;
import de.splatgames.aether.nodes.syntax.anchor.AnchorMap;
import de.splatgames.aether.nodes.syntax.anchor.AnchorPolicy;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Supplies complete stable-anchor examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AnchorSnippets {

    /**
     * Owns the snippet kinds without global framework state.
     */
    @NotNull
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File root kind.
     */
    @NotNull
    private static final SyntaxKind FILE = REGISTRY.register("anchor", "FILE", KindSpec.node());

    /**
     * Section item kind.
     */
    @NotNull
    private static final SyntaxKind SECTION = REGISTRY.register("anchor", "SECTION", KindSpec.node());

    /**
     * Entry item kind.
     */
    @NotNull
    private static final SyntaxKind ENTRY = REGISTRY.register("anchor", "ENTRY", KindSpec.node());

    /**
     * Identifier and value token kind.
     */
    @NotNull
    private static final SyntaxKind IDENT = REGISTRY.register("anchor", "IDENT", KindSpec.token());

    /**
     * Prevents construction of the snippet container.
     */
    private AnchorSnippets() {
    }

    /**
     * Builds named item paths with a same-name disambiguator.
     *
     * @return the documented anchor renderings
     */
    @NotNull
    public static @Unmodifiable List<String> anchorIds() {
        // @formatter:off
        // @start region="anchorIds"
        final GreenNode root = GreenNode.of(FILE, List.of(
                GreenNode.of(SECTION, List.of(
                        GreenToken.of(IDENT, "main"),
                        GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "port"))),
                        GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "port")))))));
        final AnchorPolicy policy = AnchorPolicy.named(KindSet.of(SECTION, ENTRY), IDENT);
        final List<String> result = AnchorMap.build(SyntaxTree.detached(root), policy)
                .ids().stream().map(AnchorId::toString).toList();
        // ["SECTION:main", "SECTION:main/ENTRY:port", "SECTION:main/ENTRY:port#1"]
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Resolves an old id after body edits and insertion of another named item.
     *
     * @return the corresponding current item text
     */
    @NotNull
    public static String anchorSurvivesEdit() {
        // @formatter:off
        // @start region="anchorSurvivesEdit"
        final GreenNode firstRoot = GreenNode.of(FILE, List.of(
                GreenNode.of(SECTION, List.of(
                        GreenToken.of(IDENT, "main"),
                        GreenNode.of(ENTRY, List.of(
                                GreenToken.of(IDENT, "port"), GreenToken.of(IDENT, "80"))),
                        GreenNode.of(ENTRY, List.of(
                                GreenToken.of(IDENT, "host"), GreenToken.of(IDENT, "local")))))));
        final GreenNode secondRoot = GreenNode.of(FILE, List.of(
                GreenNode.of(SECTION, List.of(
                        GreenToken.of(IDENT, "main"),
                        GreenNode.of(ENTRY, List.of(
                                GreenToken.of(IDENT, "port"), GreenToken.of(IDENT, "443"))),
                        GreenNode.of(ENTRY, List.of(
                                GreenToken.of(IDENT, "debug"), GreenToken.of(IDENT, "on"))),
                        GreenNode.of(ENTRY, List.of(
                                GreenToken.of(IDENT, "host"), GreenToken.of(IDENT, "remote")))))));
        final AnchorPolicy policy = AnchorPolicy.named(KindSet.of(SECTION, ENTRY), IDENT);
        final SyntaxTree first = SyntaxTree.detached(firstRoot);
        final SyntaxNode oldHost = first.root().child(SECTION).children(ENTRY).get(1);
        final AnchorId hostId = Objects.requireNonNull(AnchorMap.build(first, policy).idOf(oldHost));
        final AnchorMap current = AnchorMap.build(SyntaxTree.detached(secondRoot), policy);
        final String result = Objects.requireNonNull(current.resolve(hostId)).text();
        // "hostremote"
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Supplies a custom name function that preserves positional and named items.
     *
     * @return the documented custom-policy renderings
     */
    @NotNull
    public static @Unmodifiable List<String> anchorCustomPolicy() {
        // @formatter:off
        // @start region="anchorCustomPolicy"
        final GreenNode root = GreenNode.of(FILE, List.of(
                GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "a"))),
                GreenNode.of(ENTRY, List.of()),
                GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "a")))));
        final AnchorPolicy policy = AnchorPolicy.of(KindSet.of(ENTRY), node -> {
            final SyntaxToken key = node.firstToken();
            return key == null ? null : key.text();
        });
        final List<String> result = AnchorMap.build(SyntaxTree.detached(root), policy)
                .ids().stream().map(AnchorId::toString).toList();
        // ["ENTRY:a", "ENTRY", "ENTRY:a#1"]
        return result;
        // @end
        // @formatter:on
    }
}
