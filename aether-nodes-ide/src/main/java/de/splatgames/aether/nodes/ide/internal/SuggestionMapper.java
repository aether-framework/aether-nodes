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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Turns the suggestion of a diagnostic into an edit of the texts that the user has open, or into nothing.
 *
 * <p>An edit has to stand exactly where it was meant. So the spans go through {@link Provenance#mapToEditable} and
 * never through {@link SpanLocator#locate}: the latter widens a place inside a macro body to the whole call, which is
 * right for an underline and would make an edit replace the call. And a source unit can outlive the text it was made
 * from, so its text must equal the text of its file in this snapshot, character by character.
 *
 * <p>An edit that starts or ends between {@code \r} and {@code \n} or inside a surrogate pair is left out as well. No
 * editor has a position for such a place. The decision falls here and not when an answer is encoded, because fix-all
 * would lose all its fixes to a single one of them.
 *
 * <p>Answers about units are kept for the lifetime of the instance, which is one request on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SuggestionMapper {

    /**
     * Host generation owning the source lineage.
     */
    @NotNull
    private final HostEnvironment environment;

    /**
     * Texts of the snapshot.
     */
    @NotNull
    private final TargetCheck targets;

    /**
     * File of each source unit seen; {@code null} for a unit whose text is not the current text of a file.
     */
    @NotNull
    private final Map<SourceId, FileId> files = new HashMap<>();

    /**
     * Creates a mapper for one request.
     *
     * @param environment the owning host generation
     * @param targets the texts of the request snapshot
     * @throws NullPointerException if an argument is {@code null}
     */
    SuggestionMapper(@NotNull final HostEnvironment environment, @NotNull final TargetCheck targets) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.targets = Objects.requireNonNull(targets, "targets");
    }

    /**
     * Moves one suggestion to the current texts.
     *
     * <p>A file that was included twice has two source units. Edits that become equal in the file count once; any other
     * conflict makes the suggestion inapplicable.
     *
     * @param suggestion the suggestion as the diagnostic carries it
     * @return the moved suggestion and its edit, or {@code null} when it has placeholders or one of its edits has no
     *         exact place in a current text or splits a line break or a character
     */
    @Nullable
    MappedFix map(@NotNull final Suggestion suggestion) {
        if (suggestion.applicability() == Applicability.HAS_PLACEHOLDERS) {
            return null;
        }
        final Suggestion mapped = Provenance.mapToEditable(suggestion, this.environment.sources());
        if (mapped == null) {
            return null;
        }
        final Map<FileId, EditTable> tables = new LinkedHashMap<>();
        for (final TextEdit edit : mapped.edits()) {
            final FileId file = this.currentFile(edit.span().unit());
            final SourceText text = file == null ? null : this.targets.text(file);
            if (text == null || edit.span().end() > text.length()
                    || !hasPosition(text, edit.span().start()) || !hasPosition(text, edit.span().end())) {
                return null;
            }
            final TextReplacement replacement = new TextReplacement(edit.span().range(), edit.replacement());
            if (!tables.computeIfAbsent(file, ignored -> new EditTable()).addAll(List.of(replacement))) {
                return null;
            }
        }
        final WorkspaceEdit.Builder edits = WorkspaceEdit.builder();
        tables.forEach((file, table) -> table.edits().forEach(
                edit -> edits.replace(file, edit.range(), edit.newText())));
        return new MappedFix(mapped, edits.build());
    }

    /**
     * Reports whether an editor can name an offset by line and UTF-16 column.
     *
     * @param text the text of a file
     * @param offset an offset in it
     * @return {@code false} inside a line break or a surrogate pair
     */
    private static boolean hasPosition(@NotNull final SourceText text, final int offset) {
        final LineMap lines = text.lines();
        return lines.offsetOf(lines.lineColumn(offset, ColumnUnit.UTF16), ColumnUnit.UTF16) == offset;
    }

    /**
     * Finds the file whose current text a source unit holds.
     *
     * @param id a unit of the host lineage
     * @return the file, or {@code null} when the unit stands for no file or for another text of it
     */
    @Nullable
    private FileId currentFile(@NotNull final SourceId id) {
        final FileId known = this.files.get(id);
        if (known != null || this.files.containsKey(id)) {
            return known;
        }
        final SourceUnit unit = this.environment.sources().findUnit(id);
        final FileId named = SpanLocator.fileOf(unit, this.environment);
        final SourceText current = named == null ? null : this.targets.text(named);
        final FileId file = current != null && unit.text().asString().equals(current.asString()) ? named : null;
        this.files.put(id, file);
        return file;
    }

    /**
     * Pairs a suggestion in the current texts with the edit it makes there.
     *
     * @param suggestion the moved suggestion
     * @param edit its edits by file, never empty
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record MappedFix(@NotNull Suggestion suggestion, @NotNull WorkspaceEdit edit) {
    }
}
