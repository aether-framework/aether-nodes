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

import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.edit.SyntaxEdit;
import de.splatgames.aether.nodes.syntax.edit.SyntaxEditor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Provides typed configuration-tree queries and a value-token edit for editor integrations.
 *
 * <p>Queries compare section and key spellings case-sensitively. Entries belong to the nearest preceding named section;
 * a malformed header without a name clears that section. The edit operation retains the old value token's trivia and
 * produces both a new immutable tree and source text edits.
 *
 * <h2>Thread safety</h2>
 * All state is method-local and syntax trees are immutable, so operations are safe for concurrent use.
 *
 * <h2>Performance</h2>
 * Queries walk only the direct file items and are linear in their count. Finishing an edit is linear in tree size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfViews
 */
public final class ConfTooling {

    /**
     * Prevents construction of the tooling namespace.
     */
    private ConfTooling() {
    }

    // @formatter:off
    // @start region="confDuplicateKeys"
    /**
     * Returns every repeated section/key occurrence after its first occurrence.
     *
     * <p>The returned entries follow source order. Entries outside a named section are ignored, and equal keys in
     * different sections are independent. The tree root must be a {@link ConfKind#FILE} node.
     *
     * @param tree the configuration syntax tree
     * @return an unmodifiable list of duplicate entries in source order
     * @throws NullPointerException if {@code tree} is {@code null}
     * @throws IllegalArgumentException if the root is not a configuration file node
     */
    @NotNull
    public static @Unmodifiable List<ConfViews.Entry> duplicateKeys(@NotNull final SyntaxTree tree) {
        Objects.requireNonNull(tree, "tree");
        final List<ConfViews.Entry> duplicates = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        String section = null;
        for (final ConfViews.Item item : ConfViews.ConfFile.TYPE.require(tree.root()).items()) {
            switch (item) {
                case ConfViews.Header header -> {
                    final SyntaxToken name = header.name();
                    section = name == null ? null : name.text();
                }
                case ConfViews.Entry entry -> {
                    final SyntaxToken key = entry.key();
                    if (section != null && key != null && !seen.add(section + "\n" + key.text())) {
                        duplicates.add(entry);
                    }
                }
                case ConfViews.Directive _ -> {
                    // Directives do not change the physical section context.
                }
            }
        }
        return List.copyOf(duplicates);
    }
    // @end
    // @formatter:on

    /**
     * Finds the last entry that wins for a section and key.
     *
     * <p>Comparison is case-sensitive. Entries without a key or equals sign and entries outside a named section are
     * ignored.
     *
     * @param tree the configuration syntax tree
     * @param section the exact section name
     * @param key the exact key name
     * @return the last matching entry, or {@code null} when no entry matches
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the root is not a configuration file node
     */
    @Nullable
    public static ConfViews.Entry findEntry(@NotNull final SyntaxTree tree, @NotNull final String section,
                                            @NotNull final String key) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(key, "key");
        String currentSection = null;
        ConfViews.Entry found = null;
        for (final ConfViews.Item item : ConfViews.ConfFile.TYPE.require(tree.root()).items()) {
            switch (item) {
                case ConfViews.Header header -> {
                    final SyntaxToken name = header.name();
                    currentSection = name == null ? null : name.text();
                }
                case ConfViews.Entry entry -> {
                    final SyntaxToken entryKey = entry.key();
                    if (section.equals(currentSection) && entryKey != null && entry.assign() != null
                            && key.equals(entryKey.text())) {
                        found = entry;
                    }
                }
                case ConfViews.Directive _ -> {
                    // Directives do not change the physical section context.
                }
            }
        }
        return found;
    }

    // @formatter:off
    // @start region="confSetValue"
    /**
     * Replaces one non-empty value token while retaining its attached trivia.
     *
     * <p>{@code value} must be one non-empty physical line and may not begin or end with a space or tab. A number sign
     * inside it is ordinary value text. The entry must belong to {@code tree}; an entry from another tree is rejected
     * by the editor. Reparsing the edited text yields the same lossless syntax shape.
     *
     * @param tree the tree to edit
     * @param entry the entry whose existing value is replaced
     * @param value the replacement token text
     * @return the immutable edited tree and corresponding text edits
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the entry has no value, the replacement is unusable, or the entry belongs to
     *         another tree
     */
    @NotNull
    public static SyntaxEdit setValue(@NotNull final SyntaxTree tree, @NotNull final ConfViews.Entry entry,
                                      @NotNull final String value) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(value, "value");
        final SyntaxToken old = entry.value();
        if (old == null) {
            throw new IllegalArgumentException("entry has no value to replace");
        }
        if (value.isEmpty() || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0
                || horizontalBlank(value.charAt(0)) || horizontalBlank(value.charAt(value.length() - 1))) {
            throw new IllegalArgumentException("value must be one non-empty line without surrounding blanks");
        }
        final SyntaxEditor editor = SyntaxEditor.on(tree);
        editor.replace(old, old.green().withTokenText(value));
        return editor.finish();
    }
    // @end
    // @formatter:on

    /**
     * Reports whether a character is one of the language's surrounding value blanks.
     *
     * @param character the character to test
     * @return {@code true} for space or tab
     */
    private static boolean horizontalBlank(final char character) {
        return character == ' ' || character == '\t';
    }
}
