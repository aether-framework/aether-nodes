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

package de.splatgames.aether.nodes.syntax.edit;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded random edit batches against tree/text equivalence and determinism invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxEditorFuzzTest {

    /**
     * Maximum generated node nesting.
     */
    private static final int MAX_DEPTH = 8;

    /**
     * Maximum generated direct child count.
     */
    private static final int MAX_ARITY = 6;

    /**
     * Maximum total elements in the original random tree.
     */
    private static final int MAX_ELEMENTS = 128;

    /**
     * Maximum operations attempted in one batch.
     */
    private static final int MAX_OPERATIONS = 32;

    @FuzzTest
    @DisplayName("random batches preserve text edits mappings annotations and deterministic output")
    void editsStayConsistent(@NotNull final FuzzedDataProvider data) {
        final int[] remaining = {MAX_ELEMENTS};
        final GreenNode root = generateNode(data, 0, remaining, EditFixtures.FILE);
        final SyntaxTree tree = SyntaxTree.of(root, SourceId.of(0));
        final List<SyntaxElement> candidates = EditFixtures.elements(tree);
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        final List<Recipe> recipes = new ArrayList<>();
        final List<EditAnnotation> annotations = new ArrayList<>();
        final List<Integer> producedSizes = new ArrayList<>();
        boolean rootReplaced = false;

        try {
            final int operationCount = data.consumeInt(0, MAX_OPERATIONS);
            for (int operation = 0; operation < operationCount; operation++) {
                final SyntaxElement target = candidates.get(data.consumeInt(0, candidates.size() - 1));
                final int action = data.consumeInt(0, 4);
                final List<GreenElement> elements = replacementElements(data);
                final int gap = target instanceof SyntaxNode node
                        ? data.consumeInt(0, node.elementCount()) : 0;
                final Recipe recipe = new Recipe(action, path(target), gap, elements);
                final EditAnnotation annotation = apply(editor, target, recipe);
                recipes.add(recipe);
                if (annotation != null) {
                    annotations.add(annotation);
                    producedSizes.add(elements.size());
                }
                if (action == 0 && target.parent() == null) {
                    rootReplaced = true;
                }
            }
        } catch (final IllegalArgumentException | IllegalStateException accepted) {
            assertThat(accepted.getMessage()).isNotNull();
            return;
        }

        final SyntaxEdit edit = editor.finish();
        final SyntaxTree secondTree = SyntaxTree.of(root, SourceId.of(0));
        final SyntaxEditor secondEditor = SyntaxEditor.on(secondTree);
        for (final Recipe recipe : recipes) {
            apply(secondEditor, resolve(secondTree, recipe.path()), recipe);
        }
        final SyntaxEdit second = secondEditor.finish();

        verifyTextEdits(tree, edit);
        for (int index = 0; index < annotations.size(); index++) {
            assertThat(edit.elements(annotations.get(index))).hasSize(producedSizes.get(index));
        }
        final SyntaxElement mappedRoot = edit.map(tree.root());
        final boolean finalRootReplaced = rootReplaced;
        assertAll(
                () -> assertThat(EditFixtures.apply(tree.text(), edit.textEdits()))
                        .isEqualTo(edit.newTree().text()),
                () -> assertThat(mappedRoot == null).isEqualTo(finalRootReplaced),
                () -> {
                    if (mappedRoot != null) {
                        assertThat(mappedRoot).isEqualTo(edit.newTree().root());
                    }
                },
                () -> assertThat(second.newTree().text()).isEqualTo(edit.newTree().text()),
                () -> assertThat(second.textEdits()).isEqualTo(edit.textEdits()));
    }

    /**
     * Applies one recorded recipe to a target cursor.
     *
     * @param editor recording editor
     * @param target original target or anchor
     * @param recipe operation recipe
     * @return operation annotation, or {@code null} for deletion
     */
    @Nullable
    private static EditAnnotation apply(@NotNull final SyntaxEditor editor,
                                        @NotNull final SyntaxElement target,
                                        @NotNull final Recipe recipe) {
        return switch (recipe.action()) {
            case 0 -> editor.replace(target, recipe.elements());
            case 1 -> {
                editor.delete(target);
                yield null;
            }
            case 2 -> editor.insertBefore(target, recipe.elements());
            case 3 -> editor.insertAfter(target, recipe.elements());
            default -> {
                if (!(target instanceof SyntaxNode node)) {
                    throw new IllegalArgumentException("random child insertion selected a token");
                }
                yield editor.insertChildren(node, recipe.gap(), recipe.elements());
            }
        };
    }

    /**
     * Verifies sortedness, non-overlap and source-unit stability.
     *
     * @param tree original tree
     * @param edit completed edit
     */
    private static void verifyTextEdits(@NotNull final SyntaxTree tree, @NotNull final SyntaxEdit edit) {
        int previousEnd = 0;
        for (final TextEdit textEdit : edit.textEdits()) {
            final int minimumStart = previousEnd;
            assertAll(
                    () -> assertThat(textEdit.span().start()).isGreaterThanOrEqualTo(minimumStart),
                    () -> assertThat(textEdit.span().unit()).isEqualTo(tree.unit()));
            previousEnd = textEdit.span().end();
        }
    }

    /**
     * Generates a bounded node with at most six direct children.
     *
     * @param data remaining fuzz bytes
     * @param depth current nesting depth
     * @param remaining shared total-element budget
     * @param kind root kind for this node
     * @return generated green node
     */
    @NotNull
    private static GreenNode generateNode(@NotNull final FuzzedDataProvider data, final int depth,
                                          @NotNull final int[] remaining,
                                          @NotNull final de.splatgames.aether.nodes.kind.SyntaxKind kind) {
        remaining[0]--;
        final int maximum = Math.min(MAX_ARITY, Math.max(0, remaining[0]));
        final int childCount = data.consumeInt(0, maximum);
        final List<GreenElement> children = new ArrayList<>(childCount);
        for (int index = 0; index < childCount && remaining[0] > 0; index++) {
            if (depth < MAX_DEPTH && data.consumeBoolean()) {
                children.add(generateNode(data, depth + 1, remaining, nodeKind(data)));
            } else {
                remaining[0]--;
                children.add(generateToken(data));
            }
        }
        return GreenNode.of(kind, children);
    }

    /**
     * Generates a small replacement or insertion sequence.
     *
     * @param data remaining fuzz bytes
     * @return immutable generated elements
     */
    @NotNull
    private static List<GreenElement> replacementElements(@NotNull final FuzzedDataProvider data) {
        final int count = data.consumeInt(0, 3);
        final List<GreenElement> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            if (data.consumeBoolean()) {
                final int[] remaining = {12};
                result.add(generateNode(data, 0, remaining, nodeKind(data)));
            } else {
                result.add(generateToken(data));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Generates one token with arbitrary bounded text and trivia.
     *
     * @param data remaining fuzz bytes
     * @return generated token
     */
    @NotNull
    private static GreenToken generateToken(@NotNull final FuzzedDataProvider data) {
        return GreenToken.of(
                data.consumeBoolean() ? EditFixtures.IDENT : EditFixtures.INT,
                data.consumeString(6),
                trivia(data),
                trivia(data));
    }

    /**
     * Generates up to two arbitrary trivia pieces.
     *
     * @param data remaining fuzz bytes
     * @return immutable trivia list
     */
    @NotNull
    private static List<GreenTrivia> trivia(@NotNull final FuzzedDataProvider data) {
        final int count = data.consumeInt(0, 2);
        final List<GreenTrivia> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add(new GreenTrivia(
                    data.consumeBoolean() ? EditFixtures.WHITESPACE : EditFixtures.COMMENT,
                    data.consumeString(4)));
        }
        return List.copyOf(result);
    }

    /**
     * Chooses a valid fixture node kind.
     *
     * @param data remaining fuzz bytes
     * @return selected node kind
     */
    @NotNull
    private static de.splatgames.aether.nodes.kind.SyntaxKind nodeKind(@NotNull final FuzzedDataProvider data) {
        return switch (data.consumeInt(0, 3)) {
            case 0 -> EditFixtures.ENTRY;
            case 1 -> EditFixtures.VALUE;
            case 2 -> EditFixtures.LIST;
            default -> EditFixtures.ERROR_NODE;
        };
    }

    /**
     * Computes one original root-relative child-index path.
     *
     * @param element element to address
     * @return new path array
     */
    @NotNull
    private static int[] path(@NotNull final SyntaxElement element) {
        int depth = 0;
        SyntaxElement cursor = element;
        while (cursor.parent() != null) {
            depth++;
            cursor = cursor.parent();
        }
        final int[] result = new int[depth];
        cursor = element;
        for (int index = depth - 1; index >= 0; index--) {
            result[index] = cursor.indexInParent();
            cursor = cursor.parent();
        }
        return result;
    }

    /**
     * Resolves a recorded path in another tree over the same green shape.
     *
     * @param tree corresponding original tree
     * @param path root-relative path
     * @return corresponding red element
     */
    @NotNull
    private static SyntaxElement resolve(@NotNull final SyntaxTree tree, @NotNull final int[] path) {
        SyntaxElement result = tree.root();
        for (final int index : path) {
            result = ((SyntaxNode) result).element(index);
        }
        return result;
    }

    /**
     * Stores one deterministic operation for replay against a corresponding tree.
     *
     * @param action zero replacement, one deletion, two before, three after, four child insertion
     * @param path original target path
     * @param gap child insertion gap
     * @param elements replacement or insertion sequence
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ArrayRecordComponent")
    private record Recipe(int action, @NotNull int[] path, int gap, @NotNull List<GreenElement> elements) {

        /**
         * Defensively owns reference components.
         *
         * @throws NullPointerException if {@code path}, {@code elements} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Recipe {
            path = path.clone();
            elements = List.copyOf(elements);
        }
    }
}
