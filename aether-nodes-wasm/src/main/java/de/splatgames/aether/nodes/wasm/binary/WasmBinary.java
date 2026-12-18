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

package de.splatgames.aether.nodes.wasm.binary;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.emit.sourcemap.GeneratedMapping;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Options;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Result;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Writer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Contains an encoded WebAssembly module and its source-offset metadata.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmDeferredFunction :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final DeferredFunction run = module.deferredFunction("run", FuncType.empty());
 * module.exportFunction("run", run.handle());
 * run.encode(code -> {
 *     code.newLocal(NumType.I32, "counter");
 *     code.mark(Span.of(0, 4, 9));
 * });
 * final WasmBinary binary = module.build();
 * final FunctionLayout layout = binary.functions().getFirst();
 * return binary.size() + " " + layout.bodyStart() + ".." + layout.bodyEnd() + " " + binary.spanAt(34);
 * }
 * <!-- @formatter:on -->
 *
 * <p>The binary bytes, function layouts and warnings are immutable snapshots. Byte access returns a fresh copy.
 * Function layouts are ordered by function index and body position; warnings retain limit-check order.
 *
 * <h2>Source lookup</h2>
 * {@link #spanAt(long)} finds the defined function body containing a module offset and then selects the last source
 * mark at or before it. Offsets outside bodies and offsets before a body's first mark have no source span. Lookup costs
 * {@code O(log F + log M)} for {@code F} functions and {@code M} marks in the selected function.
 *
 * <h2>Source Map v3 export</h2>
 * {@link #sourceMapV3(String, SourceMap, SourceMapV3Options)} represents generated line 1 with zero-based columns equal
 * to absolute module byte offsets. At duplicate offsets the last mark wins. An unmapped segment at each marked body's
 * end prevents its last span from covering following bytes. The caller writes the returned JSON under the name selected
 * by {@link DebugOptions#withSourceMappingUrl(String)}. The report form retains omitted mappings and
 * {@link SourceMapV3Result#toDiagnostic(String)} converts them to {@code AN0702}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmSourceMap :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("a.tiny", "ab\ncd"));
 * final WasmModuleBuilder builder = WasmModuleBuilder.create();
 * builder.function("f", FuncType.empty(), code -> {
 *     code.mark(unit.span(0, 1));
 *     code.nop();
 *     code.mark(unit.span(3, 4));
 *     code.nop();
 * });
 * final WasmBinary binary = builder.build();
 * return binary.sourceMapV3("f.wasm", sources, SourceMapV3Options.defaults());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Equality remains identity-based because a binary is a build product rather
 * than a structural key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FunctionLayout
 */
public final class WasmBinary {

    /**
     * Encoded module bytes owned exclusively by this value.
     */
    private final byte[] bytes;

    /**
     * Module offset of the code-section payload, or zero without a code section.
     */
    private final int codeSectionPayloadStart;

    /**
     * Defined function layouts in function-index order.
     */
    @NotNull
    private final List<FunctionLayout> functions;

    /**
     * Web-engine limit warnings in checker order.
     */
    @NotNull
    private final List<Diagnostic> warnings;

    /**
     * Creates a finished immutable binary from builder-owned bytes and metadata.
     *
     * <p>The caller transfers exclusive ownership of {@code bytes} and never accesses it again.
     *
     * @param bytes the complete encoded module bytes transferred to this value
     * @param codeSectionPayloadStart the code-section payload offset, or zero without a code section
     * @param functions defined function layouts in increasing index and body order
     * @param warnings web-engine limit warnings in checker order
     * @throws NullPointerException if an array, list or list element is {@code null}
     * @throws IllegalArgumentException if the binary or metadata is internally inconsistent
     */
    @ApiStatus.Internal
    public WasmBinary(@NotNull final byte @NotNull [] bytes,
            final int codeSectionPayloadStart,
            @NotNull final List<FunctionLayout> functions,
            @NotNull final List<Diagnostic> warnings) {
        this.bytes = Objects.requireNonNull(bytes, "bytes");
        if (bytes.length < 8) {
            throw new IllegalArgumentException("a WebAssembly module needs at least its 8-byte header");
        }
        if (codeSectionPayloadStart < 0 || codeSectionPayloadStart > bytes.length) {
            throw new IllegalArgumentException(
                    "code section payload start " + codeSectionPayloadStart
                            + " lies outside a module of " + bytes.length + " bytes");
        }
        final List<FunctionLayout> functionCopy = List.copyOf(functions);
        int previousIndex = -1;
        long previousStart = -1;
        for (final FunctionLayout function : functionCopy) {
            if (function.functionIndex() <= previousIndex) {
                throw new IllegalArgumentException(
                        "function index " + function.functionIndex() + " does not follow " + previousIndex);
            }
            if (function.bodyStart() <= previousStart) {
                throw new IllegalArgumentException(
                        "body start " + function.bodyStart() + " does not follow " + previousStart);
            }
            if (function.bodyEnd() > bytes.length) {
                throw new IllegalArgumentException(
                        "function " + function.functionIndex() + " ends at " + function.bodyEnd()
                                + " beyond a module of " + bytes.length + " bytes");
            }
            previousIndex = function.functionIndex();
            previousStart = function.bodyStart();
        }
        this.codeSectionPayloadStart = codeSectionPayloadStart;
        this.functions = functionCopy;
        this.warnings = List.copyOf(warnings);
    }

    /**
     * Returns an independent copy of the encoded module bytes.
     *
     * @return a new array containing the complete WebAssembly module
     */
    public byte @NotNull [] bytes() {
        return this.bytes.clone();
    }

    /**
     * Returns the encoded module size.
     *
     * @return the byte count, always at least the eight-byte module header
     */
    @Range(from = 8, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int size() {
        return this.bytes.length;
    }

    /**
     * Returns the module offset of the code-section payload.
     *
     * <p>The offset points to the function-count LEB directly after the code section's size LEB. Zero means the module
     * has no code section.
     *
     * @return the non-negative module offset, or zero when no code section exists
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int codeSectionPayloadStart() {
        return this.codeSectionPayloadStart;
    }

    /**
     * Returns layouts for defined functions in function-index order.
     *
     * @return the unmodifiable layout snapshot
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<FunctionLayout> functions() {
        return this.functions;
    }

    /**
     * Returns web-engine implementation-limit warnings in checker order.
     *
     * <p>The list is empty when no limit is exceeded. A build configured to enforce limits as errors throws instead of
     * producing a binary with warnings.
     *
     * @return the unmodifiable warning snapshot
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> warnings() {
        return this.warnings;
    }

    /**
     * Exports source marks as Source Map v3 JSON.
     *
     * <p>The generated file has one logical line. Its zero-based columns are absolute module byte offsets. A function
     * without marks contributes no mapping. Source units missing from {@code sources} are omitted as specified by the
     * source-map writer; use {@link #sourceMapV3WithReport(String, SourceMap, SourceMapV3Options)} to inspect them.
     *
     * @param wasmFileName generated WebAssembly file name stored in the map
     * @param sources source units used to resolve marked spans
     * @param options source-map encoding options
     * @return deterministic Source Map v3 JSON
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a module offset cannot be represented as an {@code int}
     */
    @NotNull
    public String sourceMapV3(@NotNull final String wasmFileName,
            @NotNull final SourceMap sources,
            @NotNull final SourceMapV3Options options) {
        return sourceMapV3WithReport(wasmFileName, sources, options).json();
    }

    /**
     * Exports source marks as Source Map v3 JSON together with the omitted-mapping count.
     *
     * <p>Mappings are recomputed on every call in time linear in the retained marks. The returned result can create an
     * {@code AN0702} diagnostic for spans whose source units are absent from {@code sources}.
     *
     * @param wasmFileName generated WebAssembly file name stored in the map
     * @param sources source units used to resolve marked spans
     * @param options source-map encoding options
     * @return JSON and omitted-mapping report
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a module offset cannot be represented as an {@code int}
     */
    @NotNull
    public SourceMapV3Result sourceMapV3WithReport(@NotNull final String wasmFileName,
            @NotNull final SourceMap sources,
            @NotNull final SourceMapV3Options options) {
        Objects.requireNonNull(wasmFileName, "wasmFileName");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(options, "options");
        final List<GeneratedMapping> positions = new ArrayList<>();
        for (final FunctionLayout function : this.functions) {
            final List<OffsetMark> marks = function.marks();
            for (int index = 0; index < marks.size(); index++) {
                final OffsetMark mark = marks.get(index);
                if (index + 1 < marks.size()
                        && marks.get(index + 1).bodyOffset() == mark.bodyOffset()) {
                    continue;
                }
                final int column = sourceMapColumn(function.moduleOffset(mark));
                positions.add(new GeneratedMapping(0, column, mark.span(), null));
            }
            if (!marks.isEmpty()) {
                positions.add(new GeneratedMapping(0, sourceMapColumn(function.bodyEnd()), null, null));
            }
        }
        return SourceMapV3Writer.writeWithReport(wasmFileName, positions, sources, options);
    }

    /**
     * Narrows one non-negative module offset for the source-map writer.
     *
     * @param offset module-absolute byte offset
     * @return exact non-negative source-map column
     * @throws IllegalStateException if the offset exceeds the source-map integer representation
     */
    private static int sourceMapColumn(final long offset) {
        try {
            return Math.toIntExact(offset);
        } catch (final ArithmeticException exception) {
            throw new IllegalStateException("module offset exceeds the Source Map v3 column range: " + offset,
                    exception);
        }
    }

    /**
     * Finds the source span active at an absolute module offset.
     *
     * <p>The body range is half-open. At equal mark offsets the mark recorded last wins.
     *
     * @param moduleOffset the non-negative absolute byte offset in or beyond the module
     * @return the active source span, or {@code null} outside a body or before its first mark
     * @throws IllegalArgumentException if {@code moduleOffset} is negative
     */
    @Nullable
    @Contract(pure = true)
    public Span spanAt(@Range(from = 0, to = Long.MAX_VALUE) final long moduleOffset) {
        if (moduleOffset < 0) {
            throw new IllegalArgumentException("module offset must not be negative: " + moduleOffset);
        }
        int low = 0;
        int high = this.functions.size() - 1;
        FunctionLayout selected = null;
        while (low <= high) {
            final int middle = low + (high - low) / 2;
            final FunctionLayout candidate = this.functions.get(middle);
            if (moduleOffset < candidate.bodyStart()) {
                high = middle - 1;
            } else if (moduleOffset >= candidate.bodyEnd()) {
                low = middle + 1;
            } else {
                selected = candidate;
                break;
            }
        }
        if (selected == null) {
            return null;
        }

        final long bodyOffset = moduleOffset - selected.bodyStart();
        final List<OffsetMark> marks = selected.marks();
        low = 0;
        high = marks.size() - 1;
        int found = -1;
        while (low <= high) {
            final int middle = low + (high - low) / 2;
            if (marks.get(middle).bodyOffset() <= bodyOffset) {
                found = middle;
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        if (found < 0) {
            return null;
        }
        return marks.get(found).span();
    }

    /**
     * Returns a bounded binary summary without dumping module bytes or diagnostics.
     *
     * @return the size, function count and warning count
     */
    @NotNull
    @Override
    public String toString() {
        return "WasmBinary[size=" + this.bytes.length + ", functions=" + this.functions.size()
                + ", warnings=" + this.warnings.size() + "]";
    }
}
