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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.navigation.References;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.convert.SemanticTokensEncoder;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentHighlight;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLink;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLinkParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspDocumentRangeFormattingParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbol;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbolParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspHover;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspLocationLink;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspReferenceParams;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokens;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensParams;
import de.splatgames.aether.nodes.lsp.protocol.semantic.LspSemanticTokensRangeParams;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspSymbolInformation;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.internal.Wire;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Implements built-in language-feature request handlers over one captured analysis scope.
 *
 * <p>Every document handler returns {@code null} when the document is unknown or its current text is unavailable. A
 * language without the requested provider returns the feature's empty result. Semantic-token requests use physical
 * UTF-16 ranges. Structure, navigation and formatting responses convert only after the IDE layer has validated results
 * against the same revision. All proportional work observes the request cancellation token through analysis and
 * conversion.
 *
 * <p>The stateless handlers are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FeatureHandlers {

    /**
     * Mask selecting every 1,024th unit of proportional parameter conversion.
     *
     * <p>The same local polling form occurs in {@link StructureConversions} and {@link NavigationConversions}.
     */
    private static final int CANCELLATION_MASK = 1_023;

    /**
     * Hierarchical document-symbol result codec.
     */
    @NotNull
    private static final JsonCodec<List<LspDocumentSymbol>> DOCUMENT_SYMBOLS =
            JsonCodecs.listOf(LspDocumentSymbol.CODEC);

    /**
     * Flat document-symbol result codec.
     */
    @NotNull
    private static final JsonCodec<List<LspSymbolInformation>> SYMBOL_INFORMATION =
            JsonCodecs.listOf(LspSymbolInformation.CODEC);

    /**
     * Ordinary location result codec.
     */
    @NotNull
    private static final JsonCodec<List<LspLocation>> LOCATIONS = JsonCodecs.listOf(LspLocation.CODEC);

    /**
     * Definition-link result codec.
     */
    @NotNull
    private static final JsonCodec<List<LspLocationLink>> LOCATION_LINKS = JsonCodecs.listOf(LspLocationLink.CODEC);

    /**
     * Prevents construction of the stateless handler collection.
     */
    private FeatureHandlers() {
        throw new AssertionError("no instances");
    }

    /**
     * Computes hierarchical or flat document symbols according to client support.
     *
     * @param params decoded document-symbol parameters
     * @param context captured request context
     * @return encoded symbol array, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static JsonValue documentSymbols(@NotNull final LspDocumentSymbolParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Analysis analysis = context.analysis();
        final Cancellation cancellation = context.cancellation();
        final ClientCapabilities client = context.client();
        final List<DocumentSymbol> symbols = analysis.symbols(file, cancellation);
        if (client.supports(ProtocolFeature.HIERARCHICAL_DOCUMENT_SYMBOLS)) {
            return DOCUMENT_SYMBOLS.encode(StructureConversions.hierarchicalSymbols(
                    symbols, positions, client, cancellation));
        }
        return SYMBOL_INFORMATION.encode(StructureConversions.flatSymbols(
                symbols, params.textDocument().uri(), positions, client, cancellation));
    }

    /**
     * Computes folding ranges for one document.
     *
     * @param params decoded folding-range parameters
     * @param context captured request context
     * @return immutable folding ranges, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static List<LspFoldingRange> foldingRanges(@NotNull final LspFoldingRangeParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Cancellation cancellation = context.cancellation();
        final List<FoldingRange> ranges = context.analysis().folding(file, cancellation);
        return StructureConversions.foldingRanges(ranges, positions, context.client(), cancellation);
    }

    /**
     * Computes one nested selection chain for every requested position.
     *
     * @param params decoded selection-range parameters
     * @param context captured request context
     * @return immutable selection ranges, or {@code null} when the document or its text is unavailable or over-limit
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static List<LspSelectionRange> selectionRanges(@NotNull final LspSelectionRangeParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Cancellation cancellation = context.cancellation();
        final int[] offsets = new int[params.positions().size()];
        for (int index = 0; index < offsets.length; index++) {
            if ((index & CANCELLATION_MASK) == 0) {
                cancellation.checkCancelled();
            }
            offsets[index] = positions.toOffset(params.positions().get(index));
        }
        final List<SelectionChain> chains = context.analysis().selectionRanges(file, offsets, cancellation);
        if (chains.size() != offsets.length) {
            return null;
        }
        return StructureConversions.selectionRanges(chains, positions, cancellation);
    }

    /**
     * Computes document links and resolves workspace targets to client-visible URI spellings.
     *
     * @param params decoded document-link parameters
     * @param context captured request context
     * @return immutable document links, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static List<LspDocumentLink> documentLinks(@NotNull final LspDocumentLinkParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Analysis analysis = context.analysis();
        final Cancellation cancellation = context.cancellation();
        final List<DocumentLink> links = analysis.links(file, cancellation);
        return StructureConversions.documentLinks(
                links, positions, path -> uri(analysis, context, path), context.client(), cancellation);
    }

    /**
     * Computes hover information for one clamped protocol position.
     *
     * @param params decoded text-document position parameters
     * @param context captured request context
     * @return converted hover, or {@code null} when no hover or current document text is available
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static LspHover hover(@NotNull final LspTextDocumentPositionParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Hover hover = context.analysis().hover(
                new FilePosition(file, positions.toOffset(params.position())), context.cancellation());
        return hover == null ? null : NavigationConversions.hover(hover, positions, context.client());
    }

    /**
     * Computes ordinary definition locations or location links according to client support.
     *
     * @param params decoded text-document position parameters
     * @param context captured request context
     * @return encoded definition array, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static JsonValue definition(@NotNull final LspTextDocumentPositionParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Cancellation cancellation = context.cancellation();
        final List<NavigationTarget> targets = context.analysis().definition(
                new FilePosition(file, positions.toOffset(params.position())), cancellation);
        final Function<FileId, @Nullable PositionConverter> targetPositions =
                memoizedPositions(context, file, positions);
        if (context.client().supports(ProtocolFeature.DEFINITION_LINK)) {
            return LOCATION_LINKS.encode(NavigationConversions.definitionLinks(
                    targets, context::uriOf, targetPositions, cancellation));
        }
        return LOCATIONS.encode(NavigationConversions.definitionLocations(
                targets, context::uriOf, targetPositions, cancellation));
    }

    /**
     * Computes reference locations for one clamped protocol position.
     *
     * <p>The host keeps the text of a closed file until the client reports a change. So the closed files of the answer
     * are compared with the disk. When one has changed, the request ends as after any other change of the workspace,
     * and its route runs it again on the new texts. A closed file without a place in the answer is not compared,
     * because that would cost a load of every file the host has read.
     *
     * @param params decoded reference parameters
     * @param context captured request context
     * @return locations and what the user should know about them, or {@code null} when the document or its text is
     *         unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws QueryCancelledException if the captured revision is superseded or closed, also by a changed file that
     *                                 this call has found
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Blocking
    @Nullable
    public static Found references(@NotNull final LspReferenceParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Cancellation cancellation = context.cancellation();
        final References found = context.analysis().findReferences(
                new FilePosition(file, positions.toOffset(params.position())),
                params.includeDeclaration(), cancellation);
        final List<FileId> closed = found.places().stream().map(FileRange::file).distinct()
                .filter(target -> !WorkspaceEditConversions.isOpen(target, context)).toList();
        if (!closed.isEmpty() && !context.changedOnDisk(closed).isEmpty()) {
            throw QueryCancelledException.of(CancelReason.NEW_REVISION);
        }
        return new Found(NavigationConversions.locations(found.places(),
                context::uriOf, memoizedPositions(context, file, positions), cancellation), found.notice());
    }

    /**
     * Computes the document highlights for one clamped protocol position.
     *
     * <p>The IDE layer answers from the language's highlight provider or derives the highlights from its references;
     * either way every range lies in the requested document.
     *
     * @param params decoded text-document position parameters
     * @param context captured request context
     * @return immutable highlights, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static List<LspDocumentHighlight> documentHighlights(@NotNull final LspTextDocumentPositionParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Cancellation cancellation = context.cancellation();
        final List<DocumentHighlight> highlights = context.analysis().documentHighlights(
                new FilePosition(file, positions.toOffset(params.position())), cancellation);
        return NavigationConversions.documentHighlights(highlights, positions, cancellation);
    }

    /**
     * Computes full-document formatting edits in original-text coordinates.
     *
     * @param params decoded document-formatting parameters
     * @param context captured request context
     * @return immutable text edits, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static List<LspTextEdit> formatting(@NotNull final LspDocumentFormattingParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final Cancellation cancellation = context.cancellation();
        return NavigationConversions.textEdits(
                context.analysis().format(
                        file, null, NavigationConversions.formattingOptions(params.options()), cancellation),
                positions, cancellation);
    }

    /**
     * Computes range-formatting edits for one clamped and non-reversed protocol range.
     *
     * @param params decoded document-range-formatting parameters
     * @param context captured request context
     * @return immutable text edits, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static List<LspTextEdit> rangeFormatting(@NotNull final LspDocumentRangeFormattingParams params,
            @NotNull final LspRequestContext context) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final TextRange range = positions.toTextRange(params.range());
        final Cancellation cancellation = context.cancellation();
        return NavigationConversions.textEdits(
                context.analysis().format(
                        file, range, NavigationConversions.formattingOptions(params.options()), cancellation),
                positions, cancellation);
    }

    /**
     * Computes full semantic tokens for one known document.
     *
     * @param params decoded full-document parameters
     * @param context captured request context
     * @param legend language highlight legend
     * @return semantic tokens, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static LspSemanticTokens semanticTokensFull(@NotNull final LspSemanticTokensParams params,
            @NotNull final LspRequestContext context,
            @NotNull final HighlightLegend legend) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(legend, "legend");
        return semanticTokens(params.textDocument().uri(), null, context, legend);
    }

    /**
     * Computes semantic tokens intersecting one clamped document range.
     *
     * <p>Positions past the current text are clamped by the position converter. A reversed protocol range becomes an
     * empty source range and therefore an empty result.
     *
     * @param params decoded range parameters
     * @param context captured request context
     * @param legend language highlight legend
     * @return semantic tokens, or {@code null} when the document or its text is unavailable
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the captured revision is superseded or closed
     * @throws de.splatgames.aether.nodes.control.CancelledException if request cancellation is observed
     */
    @Nullable
    public static LspSemanticTokens semanticTokensRange(@NotNull final LspSemanticTokensRangeParams params,
            @NotNull final LspRequestContext context,
            @NotNull final HighlightLegend legend) {
        Objects.requireNonNull(params, "params");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(legend, "legend");
        final FileId file = context.fileOf(params.textDocument().uri());
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        final TextRange range = positions.toTextRange(params.range());
        return encode(file, range, positions, context, legend);
    }

    /**
     * Resolves one URI and encodes full or range highlights.
     *
     * @param uri client document URI
     * @param range source range, or {@code null} for the whole document
     * @param context captured request context
     * @param legend language highlight legend
     * @return semantic tokens, or {@code null} when the document or its text is unavailable
     */
    @Nullable
    private static LspSemanticTokens semanticTokens(@NotNull final String uri,
            @Nullable final TextRange range,
            @NotNull final LspRequestContext context,
            @NotNull final HighlightLegend legend) {
        final FileId file = context.fileOf(uri);
        if (file == null) {
            return null;
        }
        final PositionConverter positions = context.positions(file);
        if (positions == null) {
            return null;
        }
        return encode(file, range, positions, context, legend);
    }

    /**
     * Runs highlighting and converts its normalized tokens to protocol tuples.
     *
     * @param file target analysis file
     * @param range source range, or {@code null} for the whole document
     * @param positions current text and position converter
     * @param context captured request context
     * @param legend language highlight legend
     * @return a semantic-token result without a delta result id
     */
    @NotNull
    private static LspSemanticTokens encode(@NotNull final FileId file,
            @Nullable final TextRange range,
            @NotNull final PositionConverter positions,
            @NotNull final LspRequestContext context,
            @NotNull final HighlightLegend legend) {
        final List<HighlightToken> tokens = context.analysis().highlights(file, range, context.cancellation());
        return LspSemanticTokens.of(null, SemanticTokensEncoder.encode(
                tokens, positions.text(), legend, context.cancellation()));
    }

    /**
     * Resolves a link path through the workspace when known and otherwise renders its canonical URI.
     *
     * @param analysis captured analysis handle
     * @param context captured request context
     * @param path link target path
     * @return client-visible workspace URI or canonical path URI
     */
    @NotNull
    private static String uri(@NotNull final Analysis analysis,
            @NotNull final LspRequestContext context,
            @NotNull final VfsPath path) {
        final FileId file = analysis.fileId(path);
        return file == null ? DocumentUris.toUri(path) : context.uriOf(file);
    }

    /**
     * Finds the file that the data of an item or a hint names, without reporting an invalid URI.
     *
     * <p>A client may hand over data of another server, so an invalid URI means only that the value is not from here.
     *
     * @param uri document URI of the data
     * @param context captured request context
     * @return the file, or {@code null} for an invalid or unknown URI
     * @since 0.2.0
     */
    @Nullable
    static FileId knownFile(@NotNull final String uri, @NotNull final LspRequestContext context) {
        try {
            return context.analysis().fileId(DocumentUris.toPath(uri));
        } catch (final IllegalArgumentException failure) {
            return null;
        }
    }

    /**
     * Creates a request-local memoized target-file position lookup.
     *
     * <p>The current file is seeded from the already resolved request document. Missing target text is cached as
     * {@code null}; therefore each distinct target file causes at most one further snapshot read.
     *
     * @param context captured request context
     * @param file current request file
     * @param positions current request-file converter
     * @return target-file converter lookup, which may return {@code null}
     */
    @NotNull
    static Function<FileId, @Nullable PositionConverter> memoizedPositions(
            @NotNull final LspRequestContext context,
            @NotNull final FileId file,
            @NotNull final PositionConverter positions) {
        final Map<FileId, @Nullable PositionConverter> memo = new HashMap<>();
        memo.put(file, positions);
        return target -> {
            if (!memo.containsKey(target)) {
                memo.put(target, context.positions(target));
            }
            return memo.get(target);
        };
    }

    /**
     * Holds the answer to a references request and what the user reads after it.
     *
     * <p>The protocol has no place for a text beside the locations. The server shows it as a message of its own once
     * the answer was sent.
     *
     * @param places immutable locations
     * @param notice text for the user, or {@code null} when there is nothing to say
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Found(@NotNull @Unmodifiable List<LspLocation> places, @Nullable String notice) {

        /**
         * Codec of the answer, which is the list of locations alone.
         */
        @NotNull
        static final JsonCodec<Found> CODEC = Wire.codec("Found",
                found -> LOCATIONS.encode(found.places()), json -> new Found(LOCATIONS.decode(json), null));

        /**
         * Copies the locations.
         *
         * @throws NullPointerException if {@code places} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Found {
            places = List.copyOf(Objects.requireNonNull(places, "places"));
        }
    }
}
