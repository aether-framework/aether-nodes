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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLink;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbol;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRange;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRange;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspSymbolInformation;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Converts protocol-independent IDE structure values into LSP values for one immutable source revision.
 *
 * <p>Every source range must fit the text retained by the supplied position converter. Invalid internal ranges surface
 * as {@link IndexOutOfBoundsException}; peer positions do not enter these conversions. Results preserve provider order
 * except for line-only folding ranges, which are stably sorted by start line and longest end before one range per start
 * line is retained. Symbol and selection nesting is capped by {@link #MAX_NESTING}; deeper document symbols are hoisted
 * in pre-order rather than dropped.
 *
 * <p>All traversals are iterative and poll cancellation at least every 1,024 visited values. Folding conversion costs
 * {@code O(n log n)} for line-only clients and {@code O(n)} otherwise, plus one linear scan of each distinct line
 * whose folds need an end-of-line decision. Other conversions are linear in their returned structure. The stateless
 * operations are thread-safe and return immutable lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StructureConversions {

    /**
     * Deepest symbol level sent hierarchically, and the longest selection chain.
     */
    public static final int MAX_NESTING = 128;

    /**
     * Mask selecting every 1,024th unit of proportional work.
     *
     * <p>The same local polling form occurs in {@link NavigationConversions} and {@link FeatureHandlers}.
     */
    private static final int CANCELLATION_MASK = 1_023;

    /**
     * Exact capability path carrying a folding-result limit hint.
     */
    private static final String FOLDING_RANGE_LIMIT = "textDocument.foldingRange.rangeLimit";

    /**
     * Exact capability path declaring graceful handling of custom folding kinds.
     */
    private static final String FOLDING_KIND_VALUE_SET = "textDocument.foldingRange.foldingRangeKind.valueSet";

    /**
     * Exact capability path declaring graceful handling of all symbol kinds.
     */
    private static final String SYMBOL_KIND_VALUE_SET = "textDocument.documentSymbol.symbolKind.valueSet";

    /**
     * Stable longest-range-first ordering for line-only folds sharing a start line.
     */
    @NotNull
    private static final Comparator<LspFoldingRange> LINE_FOLDING_ORDER = Comparator
            .comparingInt(LspFoldingRange::startLine)
            .thenComparing(Comparator.comparingInt(LspFoldingRange::endLine).reversed());

    /**
     * Prevents construction of the stateless conversion namespace.
     */
    private StructureConversions() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts normalized IDE folds for the client's line or character folding mode.
     *
     * <p>Single-line folds are omitted. A line-only range excludes its final line when non-white-space text follows the
     * fold end there, preventing an indented closing delimiter from being hidden. Line-only results retain only the
     * longest fold per start line. Character results retain exact UTF-16 positions and remove adjacent exact
     * duplicates.
     * The client's valid unsigned {@code rangeLimit} keeps the first results after normalization; malformed limits are
     * ignored. {@link FoldingKind#OTHER} is sent without a kind. Standard kinds are always sent; custom kinds require
     * the client's {@code foldingRangeKind.valueSet} declaration. Collapsed text is capability-gated.
     *
     * @param ranges normalized IDE folding ranges
     * @param positions source text and UTF-16 position converter
     * @param client immutable client capabilities
     * @param cancellation cooperative cancellation token
     * @return immutable converted folding ranges
     * @throws NullPointerException if an argument, range or range kind is {@code null}
     * @throws IndexOutOfBoundsException if a range lies outside the converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspFoldingRange> foldingRanges(@NotNull final List<FoldingRange> ranges,
            @NotNull final PositionConverter positions,
            @NotNull final ClientCapabilities client,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(ranges, "ranges");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(cancellation, "cancellation");
        final String text = positions.text().asString();
        final LineMap lines = positions.text().lines();
        final boolean lineOnly = client.supports(ProtocolFeature.LINE_FOLDING_ONLY);
        final boolean collapsedText = client.supports(ProtocolFeature.FOLDING_COLLAPSED_TEXT);
        final boolean customKinds = client.find(FOLDING_KIND_VALUE_SET) instanceof JsonArray;
        final Map<Integer, Integer> lastNonWhitespaceByLine = lineOnly ? new HashMap<>() : Map.of();
        final List<LspFoldingRange> converted = new ArrayList<>(ranges.size());
        for (int index = 0; index < ranges.size(); index++) {
            poll(cancellation, index);
            final FoldingRange range = Objects.requireNonNull(ranges.get(index), "ranges[" + index + "]");
            final int start = range.start();
            final int end = range.end();
            final int startLine = lines.lineOf(start);
            final int lastLine = lines.lineOf(Math.max(start, end - 1));
            final FoldingKind foldingKind = range.kind();
            final String kind = foldingKind.equals(FoldingKind.OTHER)
                    || !foldingKind.isStandard() && !customKinds ? null : foldingKind.name();
            final String collapsed = collapsedText ? range.collapsedText() : null;
            if (lineOnly) {
                int endLine = lastLine;
                if (lines.lineOf(end) == lastLine
                        && lastNonWhitespaceOnLine(
                        text, lines, lastLine, lastNonWhitespaceByLine, cancellation) >= end) {
                    endLine--;
                }
                if (endLine > startLine) {
                    converted.add(new LspFoldingRange(startLine, null, endLine, null, kind, collapsed));
                }
            } else if (lastLine > startLine) {
                final int endOffset = lines.lineOf(end) > lastLine ? lines.lineContentEnd(lastLine) : end;
                final LspPosition startPosition = positions.toPosition(start);
                final LspPosition endPosition = positions.toPosition(endOffset);
                final LspFoldingRange value = new LspFoldingRange(
                        startPosition.line(), startPosition.character(),
                        endPosition.line(), endPosition.character(), kind, collapsed);
                if (converted.isEmpty() || !sameCoordinates(converted.getLast(), value)) {
                    converted.add(value);
                }
            }
        }
        final List<LspFoldingRange> normalized = lineOnly
                ? onePerStartLine(converted, cancellation) : converted;
        final int limit = foldingLimit(client);
        if (limit >= 0 && normalized.size() > limit) {
            return List.copyOf(normalized.subList(0, limit));
        }
        return List.copyOf(normalized);
    }

    /**
     * Converts hierarchical symbols iteratively and caps recursive protocol depth.
     *
     * <p>Provider order is preserved at every level. Deprecated symbols always use tag {@code 1}, as hierarchical
     * symbols support tag handling. A level-128 symbol receives every deeper descendant as a child without nested
     * children, in the subtree's pre-order, so no symbol is dropped.
     *
     * @param symbols top-level IDE symbols in provider order
     * @param positions source text and UTF-16 position converter
     * @param client immutable client capabilities
     * @param cancellation cooperative cancellation token
     * @return immutable top-level hierarchical symbols
     * @throws NullPointerException if an argument or symbol is {@code null}
     * @throws IndexOutOfBoundsException if a symbol range lies outside the converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspDocumentSymbol> hierarchicalSymbols(@NotNull final List<DocumentSymbol> symbols,
            @NotNull final PositionConverter positions,
            @NotNull final ClientCapabilities client,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(symbols, "symbols");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(cancellation, "cancellation");
        final boolean allKinds = client.find(SYMBOL_KIND_VALUE_SET) instanceof JsonArray;
        final List<LspDocumentSymbol> result = new ArrayList<>(symbols.size());
        for (int rootIndex = 0; rootIndex < symbols.size(); rootIndex++) {
            poll(cancellation, rootIndex);
            final DocumentSymbol root = Objects.requireNonNull(symbols.get(rootIndex), "symbols[" + rootIndex + "]");
            final Deque<SymbolFrame> pending = new ArrayDeque<>();
            pending.push(new SymbolFrame(root, 1));
            int steps = 0;
            while (!pending.isEmpty()) {
                poll(cancellation, steps++);
                final SymbolFrame frame = pending.peek();
                if (frame.level == MAX_NESTING && frame.nextChild == 0) {
                    appendFlattened(frame.symbol.children(), frame.convertedChildren,
                            positions, allKinds, cancellation);
                    frame.nextChild = frame.symbol.children().size();
                }
                if (frame.nextChild < frame.symbol.children().size()) {
                    final int childIndex = frame.nextChild++;
                    final DocumentSymbol child = Objects.requireNonNull(
                            frame.symbol.children().get(childIndex), "symbol child");
                    pending.push(new SymbolFrame(child, frame.level + 1));
                    continue;
                }
                final LspDocumentSymbol converted = hierarchicalSymbol(
                        frame.symbol, frame.convertedChildren, positions, allKinds);
                pending.pop();
                if (pending.isEmpty()) {
                    result.add(converted);
                } else {
                    pending.peek().convertedChildren.add(converted);
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Flattens hierarchical symbols in iterative pre-order.
     *
     * <p>The immediate IDE parent's name becomes {@code containerName}; top-level symbols omit it. Clients declaring
     * symbol-tag support receive tag {@code 1} for deprecated symbols. Older clients receive the deprecated boolean.
     * Clients without a symbol-kind value set receive defined fallbacks for protocol kinds above {@code Array}.
     *
     * @param symbols top-level IDE symbols in provider order
     * @param uri exact request document URI spelling
     * @param positions source text and UTF-16 position converter
     * @param client immutable client capabilities
     * @param cancellation cooperative cancellation token
     * @return immutable flat symbols in pre-order
     * @throws NullPointerException if an argument or symbol is {@code null}
     * @throws IndexOutOfBoundsException if a symbol range lies outside the converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspSymbolInformation> flatSymbols(@NotNull final List<DocumentSymbol> symbols,
            @NotNull final String uri,
            @NotNull final PositionConverter positions,
            @NotNull final ClientCapabilities client,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(symbols, "symbols");
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(cancellation, "cancellation");
        final boolean tagsSupported = client.supports(ProtocolFeature.DOCUMENT_SYMBOL_TAGS);
        final boolean allKinds = client.find(SYMBOL_KIND_VALUE_SET) instanceof JsonArray;
        final List<LspSymbolInformation> result = new ArrayList<>();
        final Deque<FlatSymbolFrame> pending = new ArrayDeque<>();
        pending.push(new FlatSymbolFrame(symbols, null));
        int visited = 0;
        while (!pending.isEmpty()) {
            final FlatSymbolFrame frame = pending.peek();
            if (frame.nextSymbol >= frame.symbols.size()) {
                pending.pop();
                continue;
            }
            poll(cancellation, visited++);
            final int index = frame.nextSymbol++;
            final DocumentSymbol symbol = Objects.requireNonNull(frame.symbols.get(index), "symbol");
            final List<Integer> tags = tagsSupported && symbol.deprecated() ? List.of(1) : List.of();
            final boolean deprecated = !tagsSupported && symbol.deprecated();
            result.add(new LspSymbolInformation(
                    symbol.name(), symbolKind(symbol.kind(), allKinds), tags, deprecated,
                    new de.splatgames.aether.nodes.lsp.protocol.LspLocation(
                            uri, positions.toRange(symbol.range())),
                    frame.containerName));
            if (!symbol.children().isEmpty()) {
                pending.push(new FlatSymbolFrame(symbol.children(), symbol.name()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Converts one selection chain per requested caret while bounding recursive protocol depth.
     *
     * <p>Ranges remain innermost first. For a chain longer than 128, the innermost 127 and original outermost range are
     * retained. Adjacent source ranges that map to the same LSP range, such as offsets on opposite sides of a CRLF
     * pair,
     * collapse to one level. Input order and one result per chain are preserved.
     *
     * @param chains IDE selection chains in request order
     * @param positions source text and UTF-16 position converter
     * @param cancellation cooperative cancellation token
     * @return immutable selection-range roots in request order
     * @throws NullPointerException if an argument, chain or range is {@code null}
     * @throws IndexOutOfBoundsException if a selection range lies outside the converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspSelectionRange> selectionRanges(@NotNull final List<SelectionChain> chains,
            @NotNull final PositionConverter positions,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(chains, "chains");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<LspSelectionRange> result = new ArrayList<>(chains.size());
        int work = 0;
        for (int chainIndex = 0; chainIndex < chains.size(); chainIndex++) {
            poll(cancellation, work++);
            final SelectionChain chain = Objects.requireNonNull(chains.get(chainIndex), "chains[" + chainIndex + "]");
            final List<TextRange> ranges = chain.ranges();
            final int ordinaryCount = ranges.size() > MAX_NESTING ? MAX_NESTING - 1 : ranges.size();
            final List<LspRange> converted = new ArrayList<>(Math.min(ranges.size(), MAX_NESTING));
            LspRange previous = null;
            for (int index = 0; index < ordinaryCount; index++) {
                poll(cancellation, work++);
                final LspRange value = positions.toRange(Objects.requireNonNull(ranges.get(index), "selection range"));
                if (!value.equals(previous)) {
                    converted.add(value);
                    previous = value;
                }
            }
            if (ranges.size() > MAX_NESTING) {
                poll(cancellation, work++);
                final LspRange outermost = positions.toRange(
                        Objects.requireNonNull(ranges.getLast(), "selection range"));
                if (!outermost.equals(previous)) {
                    converted.add(outermost);
                }
            }
            LspSelectionRange node = null;
            for (int index = converted.size() - 1; index >= 0; index--) {
                poll(cancellation, work++);
                node = LspSelectionRange.of(converted.get(index), node);
            }
            result.add(Objects.requireNonNull(node, "selection chain produced no range"));
        }
        return List.copyOf(result);
    }

    /**
     * Converts document links and capability-gates optional tooltips.
     *
     * <p>Workspace targets are rendered through {@code uris}; external targets remain verbatim. Raw resolution data is
     * always absent because links returned here are complete and need no resolve request.
     *
     * @param links IDE links in range order
     * @param positions source text and UTF-16 position converter
     * @param uris workspace-path URI renderer
     * @param client immutable client capabilities
     * @param cancellation cooperative cancellation token
     * @return immutable links in input order
     * @throws NullPointerException if an argument or link is {@code null}, or {@code uris} returns {@code null}
     * @throws IndexOutOfBoundsException if a link range lies outside the converter text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<LspDocumentLink> documentLinks(@NotNull final List<DocumentLink> links,
            @NotNull final PositionConverter positions,
            @NotNull final Function<? super VfsPath, String> uris,
            @NotNull final ClientCapabilities client,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(links, "links");
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(uris, "uris");
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(cancellation, "cancellation");
        final boolean tooltips = client.supports(ProtocolFeature.DOCUMENT_LINK_TOOLTIP);
        final List<LspDocumentLink> result = new ArrayList<>(links.size());
        for (int index = 0; index < links.size(); index++) {
            poll(cancellation, index);
            final DocumentLink link = Objects.requireNonNull(links.get(index), "links[" + index + "]");
            final VfsPath path = link.target();
            final String target = path == null
                    ? link.externalUri()
                    : Objects.requireNonNull(uris.apply(path), "uris returned null for " + path);
            result.add(new LspDocumentLink(
                    positions.toRange(link.range()), target, tooltips ? link.tooltip() : null, null));
        }
        return List.copyOf(result);
    }

    /**
     * Finds and caches a line's final non-white-space code unit.
     *
     * <p>Every end-of-line decision for the same line shares one reverse scan, so overlapping folds cannot rescan a
     * long white-space suffix. A result before the line start records that the complete line is white space.
     *
     * @param text complete source text
     * @param lines source line map
     * @param line zero-based line to inspect
     * @param cachedLastNonWhitespace mutable per-line result cache
     * @param cancellation cooperative cancellation token
     * @return final non-white-space offset, or one less than the line start
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static int lastNonWhitespaceOnLine(@NotNull final String text,
            @NotNull final LineMap lines,
            final int line,
            @NotNull final Map<Integer, Integer> cachedLastNonWhitespace,
            @NotNull final Cancellation cancellation) {
        final Integer cached = cachedLastNonWhitespace.get(line);
        if (cached != null) {
            return cached;
        }
        final int start = lines.lineStart(line);
        final int end = lines.lineContentEnd(line);
        int result = start - 1;
        for (int index = end - 1; index >= start; index--) {
            poll(cancellation, end - index - 1);
            if (!Character.isWhitespace(text.charAt(index))) {
                result = index;
                break;
            }
        }
        cachedLastNonWhitespace.put(line, result);
        return result;
    }

    /**
     * Sorts line-only folds and keeps the longest range at each start line.
     *
     * @param ranges converted line-only ranges
     * @param cancellation cooperative cancellation token
     * @return mutable normalized result
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static List<LspFoldingRange> onePerStartLine(@NotNull final List<LspFoldingRange> ranges,
            @NotNull final Cancellation cancellation) {
        ranges.sort(LINE_FOLDING_ORDER);
        final List<LspFoldingRange> result = new ArrayList<>(ranges.size());
        int previousStart = -1;
        for (int index = 0; index < ranges.size(); index++) {
            poll(cancellation, index);
            final LspFoldingRange range = ranges.get(index);
            if (range.startLine() != previousStart) {
                result.add(range);
                previousStart = range.startLine();
            }
        }
        return result;
    }

    /**
     * Compares the four required folding coordinates.
     *
     * @param left first range
     * @param right second range
     * @return whether both coordinates are equal
     */
    private static boolean sameCoordinates(@NotNull final LspFoldingRange left,
            @NotNull final LspFoldingRange right) {
        return left.startLine() == right.startLine()
                && Objects.equals(left.startCharacter(), right.startCharacter())
                && left.endLine() == right.endLine()
                && Objects.equals(left.endCharacter(), right.endCharacter());
    }

    /**
     * Decodes a valid unsigned folding-range limit.
     *
     * @param client immutable client capabilities
     * @return non-negative limit, or {@code -1} when absent or malformed
     */
    private static int foldingLimit(@NotNull final ClientCapabilities client) {
        final JsonValue value = client.find(FOLDING_RANGE_LIMIT);
        if (!(value instanceof JsonNumber number)) {
            return -1;
        }
        try {
            return JsonCodecs.UINT.decode(number);
        } catch (final JsonDecodeException ignored) {
            return -1;
        }
    }

    /**
     * Appends every descendant in pre-order as a symbol without children.
     *
     * @param roots immediate descendants to flatten
     * @param result target child list
     * @param positions source text and position converter
     * @param allKinds whether all wire symbol kinds are supported
     * @param cancellation cooperative cancellation token
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void appendFlattened(@NotNull final List<DocumentSymbol> roots,
            @NotNull final List<LspDocumentSymbol> result,
            @NotNull final PositionConverter positions,
            final boolean allKinds,
            @NotNull final Cancellation cancellation) {
        final Deque<DocumentSymbol> pending = new ArrayDeque<>();
        for (int index = roots.size() - 1; index >= 0; index--) {
            pending.push(Objects.requireNonNull(roots.get(index), "symbol child"));
        }
        int visited = 0;
        while (!pending.isEmpty()) {
            poll(cancellation, visited++);
            final DocumentSymbol symbol = pending.pop();
            result.add(hierarchicalSymbol(symbol, List.of(), positions, allKinds));
            for (int index = symbol.children().size() - 1; index >= 0; index--) {
                pending.push(Objects.requireNonNull(symbol.children().get(index), "symbol child"));
            }
        }
    }

    /**
     * Converts one symbol from already converted children.
     *
     * @param symbol IDE symbol
     * @param children converted child symbols
     * @param positions source text and position converter
     * @param allKinds whether all wire symbol kinds are supported
     * @return immutable hierarchical symbol
     */
    @NotNull
    private static LspDocumentSymbol hierarchicalSymbol(@NotNull final DocumentSymbol symbol,
            @NotNull final List<LspDocumentSymbol> children,
            @NotNull final PositionConverter positions,
            final boolean allKinds) {
        return LspDocumentSymbol.builder(
                        symbol.name(), symbolKind(symbol.kind(), allKinds),
                        positions.toRange(symbol.range()), positions.toRange(symbol.selectionRange()))
                .detail(symbol.detail())
                .tags(symbol.deprecated() ? List.of(1) : List.of())
                .children(children)
                .build();
    }

    /**
     * Maps an IDE symbol kind to a protocol value with fallbacks for clients restricted to kinds 1 through 18.
     *
     * @param kind IDE symbol kind
     * @param allKinds whether the client declares a symbol-kind value set
     * @return protocol symbol kind in {@code 1..26}
     */
    private static int symbolKind(@NotNull final SymbolKind kind, final boolean allKinds) {
        final int wire = kind.ordinal() + 1;
        if (allKinds) {
            return wire;
        }
        return switch (kind) {
            case FILE, MODULE, NAMESPACE, PACKAGE, CLASS, METHOD, PROPERTY, FIELD, CONSTRUCTOR, ENUM, INTERFACE,
                 FUNCTION, VARIABLE, CONSTANT, STRING, NUMBER, BOOLEAN, ARRAY -> wire;
            case OBJECT -> 2;
            case KEY -> 7;
            case NULL -> 13;
            case ENUM_MEMBER -> 14;
            case STRUCT -> 5;
            case EVENT -> 7;
            case OPERATOR -> 12;
            case TYPE_PARAMETER -> 5;
        };
    }

    /**
     * Polls cooperative cancellation at the shared bounded interval.
     *
     * @param cancellation cooperative cancellation token
     * @param index zero-based work index
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void poll(@NotNull final Cancellation cancellation, final int index) {
        if ((index & CANCELLATION_MASK) == 0) {
            cancellation.checkCancelled();
        }
    }

    /**
     * Holds iterative post-order state for one symbol at a protocol nesting level.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SymbolFrame {

        /**
         * IDE symbol being converted.
         */
        @NotNull
        private final DocumentSymbol symbol;

        /**
         * One-based protocol nesting level.
         */
        private final int level;

        /**
         * Converted children accumulated in provider order.
         */
        @NotNull
        private final List<LspDocumentSymbol> convertedChildren = new ArrayList<>();

        /**
         * Index of the next IDE child to visit.
         */
        private int nextChild;

        /**
         * Starts one traversal frame.
         *
         * @param symbol IDE symbol
         * @param level one-based nesting level
         */
        private SymbolFrame(@NotNull final DocumentSymbol symbol, final int level) {
            this.symbol = symbol;
            this.level = level;
        }
    }

    /**
     * Holds one list level of an iterative symbol pre-order traversal.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FlatSymbolFrame {

        /**
         * Symbols at this level in provider order.
         */
        @NotNull
        private final List<DocumentSymbol> symbols;

        /**
         * Immediate parent name, or {@code null} at the top level.
         */
        @Nullable
        private final String containerName;

        /**
         * Index of the next symbol to visit.
         */
        private int nextSymbol;

        /**
         * Starts one pre-order list frame.
         *
         * @param symbols symbols at this level
         * @param containerName immediate parent name, or {@code null}
         */
        private FlatSymbolFrame(@NotNull final List<DocumentSymbol> symbols,
                @Nullable final String containerName) {
            this.symbols = symbols;
            this.containerName = containerName;
        }
    }
}
