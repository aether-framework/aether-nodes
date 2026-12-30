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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fuzzes every configuration IDE provider over arbitrary recovered physical trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfFeaturesFuzzTest {

    /**
     * Maximum UTF-16 input length exercised during regression replay and fuzzing.
     */
    private static final int MAX_LENGTH = 2_000;

    @FuzzTest
    @DisplayName("configuration IDE providers never fail on bounded arbitrary text")
    void providersNeverFail(@NotNull final byte[] data) {
        final String decoded = new String(data, StandardCharsets.UTF_8);
        final String text = decoded.length() <= MAX_LENGTH ? decoded : decoded.substring(0, MAX_LENGTH);
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("defaults.conf", ConfIdeFixtures.DEFAULTS);
        files.put("app.conf", text);

        try (AnalysisHost host = AnalysisHost.builder(ConfServer.features()).build()) {
            final Analysis analysis = ConfIdeFixtures.open(host, files);
            final FileId app = ConfIdeFixtures.file(analysis, "app.conf");
            final List<FileDiagnostic> diagnostics = analysis.diagnostics(app, Cancellation.NONE);
            final List<DocumentSymbol> symbols = analysis.symbols(app, Cancellation.NONE);
            final List<FoldingRange> folds = analysis.folding(app, Cancellation.NONE);
            final List<DocumentLink> links = analysis.links(app, Cancellation.NONE);

            for (final FileDiagnostic diagnostic : diagnostics) {
                final DiagnosticCode code = diagnostic.diagnostic().code();
                assertFalse(code != null && "AN0950".equals(code.id()));
            }
            for (final DocumentSymbol symbol : symbols) {
                assertSymbolRanges(symbol, text.length());
            }
            for (final FoldingRange fold : folds) {
                assertTrue(fold.start() <= fold.end());
                assertTrue(fold.end() <= text.length());
            }
            for (final DocumentLink link : links) {
                assertRange(link.range(), text.length());
            }

            analysis.highlights(app, null, Cancellation.NONE);
            analysis.format(app, null, FormattingOptions.of(4, true), Cancellation.NONE);
            for (final InlayHint hint : analysis.inlayHints(app, null, Cancellation.NONE)) {
                assertTrue(hint.offset() <= text.length());
            }
            for (final CodeAction action : analysis.codeActions(
                    CodeActionRequest.of(app, TextRange.of(0, text.length())), Cancellation.NONE)) {
                assertTrue(action.edit() != null && !action.edit().files().isEmpty());
            }
            for (final int offset : List.of(0, text.length() / 2, text.length())) {
                final FilePosition caret = new FilePosition(app, offset);
                assertRange(analysis.completion(caret, CompletionTrigger.invoked(), Cancellation.NONE).range(),
                        text.length());
                assertRenameMatchesPreparation(analysis, caret);
                analysis.hover(new FilePosition(app, offset), Cancellation.NONE);
                analysis.definition(new FilePosition(app, offset), Cancellation.NONE);
            }
        }
    }

    /**
     * Renames to an unused name and expects an edit exactly where a name can be renamed.
     *
     * @param analysis the analysis of the opened files
     * @param caret the caret to rename at
     */
    private static void assertRenameMatchesPreparation(@NotNull final Analysis analysis,
                                                       @NotNull final FilePosition caret) {
        final boolean offered = analysis.prepareRename(caret, Cancellation.NONE) instanceof RenameTarget;
        final RenameResult result = analysis.rename(caret, "UNUSED.NAME.OF.THE.FUZZ.TEST", Cancellation.NONE);
        assertEquals(offered, result instanceof RenameResult.Edits);
    }

    /**
     * Validates one symbol tree against the current physical text bounds.
     *
     * @param symbol top-level symbol to inspect
     * @param length current text length
     */
    private static void assertSymbolRanges(@NotNull final DocumentSymbol symbol, final int length) {
        assertRange(symbol.range(), length);
        assertTrue(symbol.range().contains(symbol.selectionRange()));
        for (final DocumentSymbol child : symbol.children()) {
            assertRange(child.range(), length);
            assertTrue(child.range().contains(child.selectionRange()));
            assertTrue(symbol.range().contains(child.range()));
        }
    }

    /**
     * Validates a half-open range against a current text length.
     *
     * @param range range to validate
     * @param length current text length
     */
    private static void assertRange(@NotNull final TextRange range, final int length) {
        Objects.requireNonNull(range, "range");
        assertTrue(range.start() <= range.end());
        assertTrue(range.end() <= length);
    }
}
