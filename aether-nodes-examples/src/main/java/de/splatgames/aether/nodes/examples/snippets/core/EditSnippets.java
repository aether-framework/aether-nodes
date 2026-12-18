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

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxVerifier;
import de.splatgames.aether.nodes.syntax.edit.SyntaxEdit;
import de.splatgames.aether.nodes.syntax.edit.SyntaxEditor;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Supplies complete batch syntax-edit examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EditSnippets {

    /**
     * Owns snippet kinds without global state.
     */
    @NotNull
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * File root kind.
     */
    @NotNull
    private static final SyntaxKind FILE = REGISTRY.register("edit", "FILE", KindSpec.node());

    /**
     * Identifier token kind.
     */
    @NotNull
    private static final SyntaxKind IDENT = REGISTRY.register("edit", "IDENT", KindSpec.token());

    /**
     * Whitespace trivia kind.
     */
    @NotNull
    private static final SyntaxKind WHITESPACE = REGISTRY.register("edit", "WHITESPACE", KindSpec.trivia());

    /**
     * Prevents construction of the snippet container.
     */
    private EditSnippets() {
    }

    /**
     * Replaces one token while retaining its trivia.
     *
     * @return documented edited text
     */
    @NotNull
    public static String editReplaceToken() {
        // @formatter:off
        // @start region="editReplaceToken"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenToken.of(
                        IDENT,
                        "old",
                        List.of(),
                        List.of(new GreenTrivia(WHITESPACE, " ")))));
        final SyntaxToken oldName = SyntaxTree.detached(green).root().token(IDENT);
        final SyntaxEditor editor = SyntaxEditor.on(oldName.tree());
        editor.replace(oldName, oldName.green().withTokenText("new"));
        final String result = editor.finish().newTree().text();
        // "new "
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Applies insertion and deletion in one original-coordinate batch.
     *
     * @return documented deterministic tree dump
     */
    @NotNull
    public static String editBatchInsert() {
        // @formatter:off
        // @start region="editBatchInsert"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
        final SyntaxTree tree = SyntaxTree.detached(green);
        final SyntaxElement first = tree.root().element(0);
        final SyntaxElement second = tree.root().element(1);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.insertBefore(second, List.of(GreenToken.of(IDENT, "x")));
        editor.delete(first);
        final String result = SyntaxDump.indented(editor.finish().newTree().root());
        // FILE@0..2\n  IDENT@0..1 "x"\n  IDENT@1..2 "b"\n
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Applies generated source edits to old text.
     *
     * @return documented transformed text
     */
    @NotNull
    public static String editTextEdits() {
        // @formatter:off
        // @start region="editTextEdits"
        final SourceId unit = SourceId.of(0);
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenToken.of(IDENT, "old")));
        final SyntaxTree tree = SyntaxTree.of(green, unit);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(tree.root().element(0), GreenToken.of(IDENT, "new"));
        final SyntaxEdit edit = editor.finish();
        String result = tree.text();
        for (int index = edit.textEdits().size() - 1; index >= 0; index--) {
            final TextEdit textEdit = edit.textEdits().get(index);
            result = result.substring(0, textEdit.span().start())
                    + textEdit.replacement()
                    + result.substring(textEdit.span().end());
        }
        // "new"
        return result;
        // @end
        // @formatter:on
    }

    /**
     * Reparses a tree's lossless text and verifies its complete green structure.
     *
     * @return immutable structural problems, empty for the matching reparse
     */
    @NotNull
    public static @Unmodifiable List<SyntaxProblem> editVerifyReparse() {
        // @formatter:off
        // @start region="editVerifyReparse"
        final GreenNode green = GreenNode.of(
                FILE, List.of(GreenToken.of(IDENT, "name")));
        final SyntaxTree tree = SyntaxTree.detached(green);
        return SyntaxVerifier.verifyReparse(tree, text -> SyntaxTree.detached(
                GreenNode.of(FILE, List.of(GreenToken.of(IDENT, text)))));
        // @end
        // @formatter:on
    }

    /**
     * Maps one untouched sibling and observes one replaced element becoming absent.
     *
     * @return documented deletion flag and translated range
     */
    @NotNull
    public static @Unmodifiable List<Object> editMapAcrossEdit() {
        // @formatter:off
        // @start region="editMapAcrossEdit"
        final GreenNode green = GreenNode.of(
                FILE,
                List.of(GreenToken.of(IDENT, "a"), GreenToken.of(IDENT, "b")));
        final SyntaxTree tree = SyntaxTree.detached(green);
        final SyntaxElement replaced = tree.root().element(0);
        final SyntaxElement untouched = tree.root().element(1);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(replaced, GreenToken.of(IDENT, "long"));
        final SyntaxEdit edit = editor.finish();
        final List<Object> result = List.of(
                edit.map(replaced) == null,
                edit.map(untouched).fullRange());
        // [true, TextRange[start=4, end=5]]
        return result;
        // @end
        // @formatter:on
    }
}
