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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.ide.internal.CheckFileQuery;
import de.splatgames.aether.nodes.ide.internal.ParseQuery;
import de.splatgames.aether.nodes.ide.internal.TokensQuery;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Declares reusable queries evaluated by an {@link AnalysisHost}.
 *
 * <p>{@link #PARSE} and {@link #TOKENS} never backdate because their values carry source-unit or token-buffer identity.
 * {@link #CHECK_FILE} returns only an integer firewall value and backdates normally; its useful output is accumulated
 * diagnostics. Reading these definitions in an incremental engine not created by an analysis host fails with an
 * {@link IllegalStateException} provider cause.
 *
 * <h2>Incremental tokens</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=languageFeaturesRelex :
 * final LanguageFeatures features = LanguageFeatures.builder("tiny")
 *         .syntax(SYNTAX)
 *         .restartableLexer(LEXER, VOCABULARY,
 *                 LexOptions.defaults()
 *                         .withStates(ModeTable.create(LexOptions.defaults().initialModes()))
 *                         .withLookahead(true))
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final VfsPath path = VfsPath.of("mem:///tokens.tiny");
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "a + b", List.of()).build());
 *     final Analysis analysis = host.snapshot();
 *     final FileId file = analysis.fileId(path);
 *     return analysis.query(IdeQueries.TOKENS, file, Cancellation.NONE).size();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Compatibility and thread safety</h2>
 * The query surface is experimental and may change before promotion. Definitions are immutable process-wide values and
 * are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IdeInputs
 */
@ApiStatus.Experimental
public final class IdeQueries {

    /**
     * Parses effective file text and accumulates load and syntax diagnostics.
     */
    @NotNull
    public static final QueryDef<FileId, ParsedFile> PARSE = QueryDef
            .builder("ide.parse", ParseQuery::compute)
            .noBackdate()
            .describe((final FileId file) -> "file " + file.index())
            .build();

    /**
     * Runs syntax and language diagnostics; read its diagnostics accumulator rather than its integer value.
     */
    @NotNull
    public static final QueryDef<FileId, Integer> CHECK_FILE = QueryDef
            .builder("ide.checkFile", CheckFileQuery::compute)
            .describe((final FileId file) -> "file " + file.index())
            .build();

    /**
     * Produces complete tokens through the registered restartable lexer.
     */
    @NotNull
    public static final QueryDef<FileId, TokenBuffer> TOKENS = QueryDef
            .builder("ide.tokens", TokensQuery::compute)
            .noBackdate()
            .describe((final FileId file) -> "file " + file.index())
            .build();

    /**
     * Prevents construction of the static definition holder.
     */
    private IdeQueries() {
        throw new AssertionError("no instances");
    }
}
