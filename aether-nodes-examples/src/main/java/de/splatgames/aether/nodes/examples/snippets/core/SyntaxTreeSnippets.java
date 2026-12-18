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
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxNodePtr;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.tree.WalkControl;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Supplies complete positioned syntax-tree examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SyntaxTreeSnippets {

    /**
     * Owns the snippet kinds without global state.
     */
    @NotNull
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File root kind.
     */
    @NotNull
    private static final SyntaxKind FILE = REGISTRY.register("red", "FILE", KindSpec.node());

    /**
     * Entry wrapper kind.
     */
    @NotNull
    private static final SyntaxKind ENTRY = REGISTRY.register("red", "ENTRY", KindSpec.node());

    /**
     * Identifier token kind.
     */
    @NotNull
    private static final SyntaxKind IDENT = REGISTRY.register("red", "IDENT", KindSpec.token());

    /**
     * Prevents construction of the snippet container.
     */
    private SyntaxTreeSnippets() {
    }

    /**
     * Navigates from a positioned root to a token and its ranges.
     *
     * @return documented text, semantic range and complete range
     */
    @NotNull
    public static @Unmodifiable List<Object> redNavigate() {
        // @formatter:off
        // @start region="redNavigate"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenToken.of(IDENT, "name")));
        final SyntaxTree tree = SyntaxTree.detached(green);
        final SyntaxToken name = tree.root().token(IDENT);
        final List<Object> result = List.of(name.text(), name.range(), name.fullRange());
        // ["name", TextRange[start=0, end=4], TextRange[start=0, end=4]]
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Chooses the right-hand token at a caret boundary.
     *
     * @return documented preferred token text
     */
    @NotNull
    public static String redTokenAtOffset() {
        // @formatter:off
        // @start region="redTokenAtOffset"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
        final SyntaxTree tree = SyntaxTree.detached(green);
        final TokenAtOffset atCaret = tree.root().tokenAtOffset(1);
        final String result = atCaret.preferRight().text();
        // "b"
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Renders a deterministic indented subtree dump.
     *
     * @return documented dump with a final newline
     */
    @NotNull
    public static String redDumpIndented() {
        // @formatter:off
        // @start region="redDumpIndented"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenToken.of(IDENT, "x")));
        final String result = SyntaxDump.indented(SyntaxTree.detached(green).root());
        // FILE@0..1\n  IDENT@0..1 "x"\n
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Resolves one value pointer in another tree over the same green shape.
     *
     * @return whether the corresponding node resolved
     */
    public static boolean redPointer() {
        // @formatter:off
        // @start region="redPointer"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "x")))));
        final SyntaxTree first = SyntaxTree.detached(green);
        final SyntaxNodePtr pointer = SyntaxNodePtr.of(first.root().child(ENTRY));
        final SyntaxTree second = SyntaxTree.detached(green);
        final boolean result = pointer.resolve(second) != null;
        // true
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Replaces one token and receives a detached persistent tree.
     *
     * @return documented replacement text
     */
    @NotNull
    public static String redReplaceWith() {
        // @formatter:off
        // @start region="redReplaceWith"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenToken.of(IDENT, "old")));
        final SyntaxToken oldName = SyntaxTree.detached(green).root().token(IDENT);
        final SyntaxTree replaced = oldName.replaceWith(GreenToken.of(IDENT, "new"));
        final String result = replaced.text();
        // "new"
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Walks node kinds in preorder with the generic visitor protocol.
     *
     * @return documented node-kind order
     */
    @NotNull
    public static @Unmodifiable List<String> redWalk() {
        // @formatter:off
        // @start region="redWalk"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenNode.of(ENTRY, List.of(GreenToken.of(IDENT, "x")))));
        final List<String> kinds = new ArrayList<>();
        SyntaxTree.detached(green).root().walk((node, _) -> {
            kinds.add(node.kind().name());
            return WalkControl.CONTINUE;
        });
        final List<String> result = List.copyOf(kinds);
        // ["FILE", "ENTRY"]
        return result;
        // @end
        // @formatter:on
    }
}
