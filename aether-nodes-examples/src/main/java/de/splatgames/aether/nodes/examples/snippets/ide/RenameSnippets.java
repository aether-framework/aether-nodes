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

package de.splatgames.aether.nodes.examples.snippets.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.preprocess.ide.RejectReason;
import de.splatgames.aether.nodes.preprocess.ide.RenameFeasibility;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Supplies complete rename examples for public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class RenameSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private RenameSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Renames a word in one document, first to a free name and then to one that is taken.
     *
     * @return the starts of the changed places and the reason of the refusal
     */
    @NotNull
    public static List<String> renameProvider() {
        // @formatter:off
        // @start region="renameProvider"
        final RenameProvider provider = new RenameProvider() {
            @Nullable
            @Override
            public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
                final SyntaxToken word = wordTouching(context, offset);
                return word == null ? null : RenameTarget.of(word.range());
            }

            @NotNull
            @Override
            public RenameResult rename(@NotNull final FeatureContext context,
                                       @NotNull final RenameTarget target,
                                       @NotNull final String newName) {
                if (!newName.matches("[a-z]+")) {
                    return RenameRefusal.of("a word has only the letters a to z");
                }
                final String oldName = target.placeholder();
                final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
                for (final SyntaxToken word : NavigationSnippets.words(context)) {
                    if (word.text().equals(newName)) {
                        return RenameRefusal.of("the word `" + newName + "` is already used")
                                .withPlace(new FileRange(context.file(), word.range()));
                    }
                    if (word.text().equals(oldName)) {
                        edit.replace(context.file(), word.range(), newName);
                    }
                }
                return RenameResult.of(edit.build());
            }
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(NavigationSnippets.SYNTAX)
                .rename(provider)
                .build();
        // @end
        // @formatter:on
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final VfsPath path = VfsPath.of("mem:///rename.words");
            host.apply(WorkspaceChange.builder().setOverlay(path, "a bcd a", List.of()).build());
            final Analysis analysis = host.snapshot();
            final FilePosition caret = new FilePosition(analysis.fileId(path), 7);
            return List.of(
                    describe(analysis.rename(caret, "x", Cancellation.NONE)),
                    describe(analysis.rename(caret, "bcd", Cancellation.NONE)));
        }
    }

    /**
     * Turns the mapping of uses that pass through macros into the answer of a rename, once mapped and once rejected.
     *
     * @return the starts of the changed places and the reason of the refusal
     */
    @NotNull
    public static List<String> renameMacroUses() {
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(NavigationSnippets.SYNTAX)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final VfsPath path = VfsPath.of("mem:///macros.words");
            host.apply(WorkspaceChange.builder().setOverlay(path, "a bcd a", List.of()).build());
            final Analysis analysis = host.snapshot();
            return analysis.inFile(analysis.fileId(path), Cancellation.NONE, context -> List.of(
                    describe(renameMacroUses(context, new RenameFeasibility.Allowed(
                            List.of(context.unit().span(0, 1), context.unit().span(6, 7))), "x")),
                    describe(renameMacroUses(context, new RenameFeasibility.Rejected(
                            context.unit().span(2, 5), "SWAP", RejectReason.IN_DEFINITION_BODY), "x"))));
        }
    }

    /**
     * Turns the mapping of uses into the answer of a rename.
     *
     * @param context active feature context
     * @param feasibility mapping of every use of the name
     * @param newName the new name
     * @return one edit per mapped use, or a refusal
     */
    @NotNull
    private static RenameResult renameMacroUses(@NotNull final FeatureContext context,
                                                @NotNull final RenameFeasibility feasibility,
                                                @NotNull final String newName) {
        // @formatter:off
        // @start region="renameMacroUses"
        return switch (feasibility) {
            case RenameFeasibility.Allowed allowed -> {
                final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
                for (final Span use : allowed.edits()) {
                    final FileRange place = context.locate(use);
                    if (place == null) {
                        yield RenameRefusal.of("a use of this name is in no file");
                    }
                    edit.replace(place.file(), place.range(), newName);
                }
                yield RenameResult.of(edit.build());
            }
            case RenameFeasibility.Rejected rejected -> RenameRefusal.of(rejected.macroName() == null
                    ? "a use of this name comes out of a macro"
                    : "a use of this name comes out of the macro `" + rejected.macroName() + "`");
        };
        // @end
        // @formatter:on
    }

    /**
     * Creates a target whose written form differs from the name.
     *
     * @return {@code "max size"}
     */
    @Nullable
    public static String renameTargetPlaceholder() {
        // @formatter:off
        // @start region="renameTargetPlaceholder"
        // The file has "max size" with its quotes; the user edits the name without them.
        final RenameTarget target = RenameTarget.of(TextRange.of(4, 14)).withPlaceholder("max size");
        // @end
        // @formatter:on
        return target.placeholder();
    }

    /**
     * Creates a refusal that names the place in the way.
     *
     * @return the reason and the place
     */
    @NotNull
    public static String renameRefusalPlace() {
        final FileId file = new FileId(0);
        // @formatter:off
        // @start region="renameRefusalPlace"
        final RenameRefusal refusal = RenameRefusal.of("the name `limit` is already used")
                .withPlace(new FileRange(file, TextRange.of(12, 17)));
        // @end
        // @formatter:on
        return describe(refusal);
    }

    /**
     * Finds the word that contains a caret or ends at it.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @return the word, or {@code null}
     */
    @Nullable
    private static SyntaxToken wordTouching(@NotNull final FeatureContext context, final int offset) {
        return NavigationSnippets.words(context).stream()
                .filter(word -> word.range().start() <= offset && offset <= word.range().end())
                .findFirst()
                .orElse(null);
    }

    /**
     * Describes an answer of a rename.
     *
     * @param result the answer
     * @return the starts of the changed places, or the reason and the starts of the places in the way
     */
    @NotNull
    private static String describe(@NotNull final RenameResult result) {
        return switch (result) {
            case RenameResult.Edits edits -> edits.edit().files().stream()
                    .flatMap(file -> edits.edit().edits(file).stream())
                    .map(edit -> edit.range().start() + " -> " + edit.newText())
                    .collect(Collectors.joining(", "));
            case RenameRefusal refusal -> refusal.reason() + refusal.places().stream()
                    .map(place -> place.range().start())
                    .toList();
        };
    }
}
