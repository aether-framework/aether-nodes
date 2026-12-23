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

package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renames a word in every open file and in some closed ones.
 *
 * <p>The word {@code builtin} cannot be renamed, and a name that is a word of any of the files already is refused with
 * all its places.
 *
 * @param closed files that are searched although they need not be open, as long as they have a text
 * @author Erik Pförtner
 * @since 0.2.0
 */
record WordRename(@NotNull List<VfsPath> closed) implements RenameProvider {

    /**
     * Finds the words of a text.
     */
    @NotNull
    private static final Pattern WORD = Pattern.compile("[A-Za-z][A-Za-z0-9]*");

    /**
     * Finds the word that contains the caret or ends at it.
     *
     * @param context file context
     * @param offset caret
     * @return the word, a refusal for {@code builtin}, or {@code null} without a word
     */
    @Nullable
    @Override
    public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
        final Matcher word = wordAt(context, offset);
        if (word == null) {
            return null;
        }
        return word.group().equals("builtin") ? RenameRefusal.of("`builtin` is built in")
                : RenameTarget.of(TextRange.of(word.start(), word.end()));
    }

    /**
     * Replaces the word in all files.
     *
     * @param context file context
     * @param offset caret
     * @param newName new name
     * @return the edits, or a refusal with every place of the new name
     */
    @NotNull
    @Override
    public RenameResult rename(@NotNull final FeatureContext context, final int offset,
                               @NotNull final String newName) {
        final String oldName = Objects.requireNonNull(wordAt(context, offset)).group();
        final Set<FileId> files = new LinkedHashSet<>(context.analysis().openFiles());
        for (final VfsPath path : this.closed) {
            if (context.resolver().load(path.resource(), context.cancellation()) instanceof LoadResult.Loaded) {
                files.add(Objects.requireNonNull(context.analysis().fileId(path)));
            }
        }
        final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
        RenameRefusal refusal = RenameRefusal.of("the name `" + newName + "` is already used");
        for (final FileId file : files) {
            final Matcher word = WORD.matcher(context.query(IdeQueries.PARSE, file).text().asString());
            while (word.find()) {
                final TextRange range = TextRange.of(word.start(), word.end());
                if (word.group().equals(newName)) {
                    refusal = refusal.at(new FileRange(file, range));
                } else if (word.group().equals(oldName)) {
                    edit.replace(file, range, newName);
                }
            }
        }
        return refusal.places().isEmpty() ? RenameResult.of(edit.build()) : refusal;
    }

    /**
     * Finds the word that contains or touches an offset.
     *
     * @param context file context
     * @param offset caret
     * @return a matcher at the word, or {@code null}
     */
    @Nullable
    private static Matcher wordAt(@NotNull final FeatureContext context, final int offset) {
        final Matcher word = WORD.matcher(context.text().asString());
        while (word.find()) {
            if (word.start() <= offset && offset <= word.end()) {
                return word;
            }
        }
        return null;
    }
}
