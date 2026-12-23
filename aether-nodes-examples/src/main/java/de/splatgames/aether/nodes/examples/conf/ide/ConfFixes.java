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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.examples.conf.ConfCheck;
import de.splatgames.aether.nodes.examples.conf.ConfViews;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.KitConfigCodes;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.schema.TableSchema;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Offers repairs for the diagnostics of a configuration file.
 *
 * <p>The diagnostic of a misspelled key carries its repair, which the host offers by itself; only the title comes from
 * here. The one of a missing key has none, so an action adds the key.
 *
 * <h2>Thread safety</h2>
 * The class is stateless and safe for concurrent requests.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ConfFixes {

    /**
     * Prevents construction of the stateless provider.
     */
    private ConfFixes() {
    }

    /**
     * Names the new text of a fix that replaces one text.
     *
     * <p>The message of the schema says why a repair makes sense, {@code a key with a similar name exists}. That fits
     * below a diagnostic in the terminal, where the new text follows. The entry of a menu has to say it itself.
     *
     * @param context the active request context
     * @param diagnostic the diagnostic that carries the fix
     * @param suggestion the fix
     * @return a title such as {@code Change to `host`} for a replacement, otherwise the default presentation
     * @throws NullPointerException if {@code suggestion} is {@code null}
     */
    @NotNull
    static QuickFix nameReplacement(@NotNull final FeatureContext context, @NotNull final FileDiagnostic diagnostic,
                                    @NotNull final Suggestion suggestion) {
        final QuickFix fix = QuickFix.of(suggestion);
        final TextEdit edit = suggestion.edits().getFirst();
        return suggestion.edits().size() > 1 || edit.isInsertion() || edit.replacement().isBlank()
                ? fix : fix.withTitle("Change to `" + edit.replacement() + "`");
    }

    // @formatter:off
    // @start region="confMissingKeyAction"
    /**
     * Offers to add each required key that has no value.
     *
     * @param context the active request context
     * @param request the place and the wanted kinds; the host drops other kinds
     * @param diagnostics the diagnostics at the place
     * @return one action for each missing key, empty when no such diagnostic stands at the place
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<CodeAction> addMissingKeys(@NotNull final FeatureContext context,
                                           @NotNull final CodeActionRequest request,
                                           @NotNull final List<FileDiagnostic> diagnostics) {
        Objects.requireNonNull(request, "request");
        final List<FileDiagnostic> missing = diagnostics.stream()
                .filter(found -> KitConfigCodes.MISSING_REQUIRED_KEY.equals(found.diagnostic().code()))
                .toList();
        if (missing.isEmpty()) {
            return List.of();
        }
        final List<CodeAction> actions = new ArrayList<>();
        for (final ConfigPath key : missingKeys(context)) {
            final WorkspaceEdit edit = insertKey(context, key);
            actions.add(CodeAction.of("Add `" + key + "`", CodeActionKind.QUICK_FIX, edit)
                    .withSolved(missing));
        }
        return List.copyOf(actions);
    }
    // @end
    // @formatter:on

    /**
     * Finds the required keys without a value.
     *
     * @param context the active request context
     * @return the paths in the order of the schema
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static List<ConfigPath> missingKeys(@NotNull final FeatureContext context) {
        final ResolvedConfig config = ConfCheck.check(context.unit(), context.resolver(), ConfServer.budget(context),
                Diagnostics.create(), context.cancellation());
        final TableSchema root = ConfCheck.SCHEMA.root();
        final List<ConfigPath> missing = new ArrayList<>();
        for (final String section : root.keyNames()) {
            final TableSchema table = root.table(section);
            if (table == null) {
                continue;
            }
            for (final String key : table.keyNames()) {
                final ConfigPath path = ConfigPath.of(section, key);
                if (table.isRequired(key) && config.find(path) == null) {
                    missing.add(path);
                }
            }
        }
        return List.copyOf(missing);
    }

    /**
     * Writes a key without a value behind the header of its section, or at the end with a new header.
     *
     * <p>A header in an inactive branch or in an included file does not count, because a key added there would not
     * repair the requested file.
     *
     * @param context the active request context
     * @param key the section and the key
     * @return an insertion in the requested file
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static WorkspaceEdit insertKey(@NotNull final FeatureContext context, @NotNull final ConfigPath key) {
        final SourceText text = context.text();
        final String newLine = text.asString().contains("\r\n") ? "\r\n" : "\n";
        final String section = key.segments().getFirst();
        final String entry = key.last() + " = ";
        for (final ConfViews.Item item : ConfServer.activeItems(context)) {
            context.cancellation().checkCancelled();
            final SyntaxToken name = item instanceof final ConfViews.Header header ? header.name() : null;
            final FileRange written = name == null || !name.text().equals(section) ? null : context.locate(name.span());
            if (written != null && written.file().equals(context.file())) {
                final int line = text.lines().lineOf(written.range().end());
                return insert(context, text.lines().lineContentEnd(line), newLine + entry);
            }
        }
        final boolean freshLine = text.length() == 0 || text.charAt(text.length() - 1) == '\n';
        return insert(context, text.length(),
                (freshLine ? "" : newLine) + "[" + section + "]" + newLine + entry + newLine);
    }

    /**
     * Creates an edit that inserts one text into the requested file.
     *
     * @param context the active request context
     * @param offset the place of the insertion
     * @param text the text to insert
     * @return the edit
     */
    @NotNull
    private static WorkspaceEdit insert(@NotNull final FeatureContext context, final int offset,
                                        @NotNull final String text) {
        return WorkspaceEdit.builder().replace(context.file(), TextRange.empty(offset), text).build();
    }
}
