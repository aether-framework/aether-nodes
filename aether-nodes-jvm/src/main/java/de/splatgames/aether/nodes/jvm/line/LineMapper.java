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

package de.splatgames.aether.nodes.jvm.line;

import de.splatgames.aether.nodes.jvm.internal.LineSession;
import de.splatgames.aether.nodes.jvm.internal.LineSessions;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.CodeBuilder;
import java.util.Objects;

/**
 * Marks source spans while a single generated class is being emitted.
 *
 * <h2>Strategies</h2>
 * <p>{@link #synthetic()} is the default for generated code. It assigns one stable line identifier to each distinct
 * marked span, preserving exact spans across source units for guest trace translation. {@link #direct(SourceMap,
 * SourceId)} writes physical one-based lines from one editable display unit, making ordinary JVM stack traces show
 * guest lines directly but rejecting lines above 65,535 and code from any other unit. Direct mapping does not apply
 * presumed line remaps such as {@code #line}. {@link #none()} records no mapping and writes no source attribute of its
 * own.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=syntheticLines :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "value"));
 * final LineMapper lines = LineMapper.synthetic();
 * final EmittedClass emitted = JvmEmitter.defaults().emit(
 *         ClassDesc.of("example.SyntheticLines"), lines, classBuilder -> classBuilder.withMethodBody(
 *                 "run", MethodTypeDesc.of(ConstantDescs.CD_void),
 *                 ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
 *                     lines.mark(code, unit.span(0, 5));
 *                     code.return_();
 *                 })).emittedOrThrow();
 * return unit.span(0, 5).equals(emitted.lineMap().spanOf(1));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * <p>A stateful mapper belongs to exactly one emitted class. Pass it to
 * {@link de.splatgames.aether.nodes.jvm.JvmEmitter#emit(java.lang.constant.ClassDesc, LineMapper,
 * java.util.function.Consumer)}, then call {@link #mark(CodeBuilder, Span)} only from that emission's body. Reusing a
 * mapper for another class is rejected, and marks before binding or after emission are rejected. Nested code-builder
 * blocks remain valid because ownership follows the emitted class's constant pool rather than builder identity.
 *
 * <h2>Thread safety</h2>
 * <p>Synthetic and direct instances are mutable and confined to the emitting thread after binding. Their initial claim
 * is atomic, so concurrent emission calls with one mapper admit exactly one. The mapper returned by {@link #none()} is
 * stateless, shared and safe for concurrent use across classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JvmLineMap
 */
public sealed interface LineMapper permits LineMapper.Synthetic, LineMapper.Direct, LineMapper.None {

    /**
     * Creates a synthetic mapper using {@value Synthetic#DEFAULT_SOURCE_FILE} as its class-file source name.
     *
     * @return a fresh stateful mapper for one class
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    static LineMapper synthetic() {
        return synthetic(Synthetic.DEFAULT_SOURCE_FILE);
    }

    /**
     * Creates a synthetic mapper whose identifiers preserve exact marked spans in first-mark order.
     *
     * <p>The name is written as the class's initial {@code SourceFile} value. A class body may replace that
     * non-multiple attribute; the resulting {@link JvmLineMap} reports the value actually written.
     *
     * @param sourceFileName the non-empty exact {@code SourceFile} value
     * @return a fresh stateful mapper for one class
     * @throws NullPointerException if {@code sourceFileName} is {@code null}
     * @throws IllegalArgumentException if the name is empty or longer than 65,535 modified UTF-8 bytes
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static LineMapper synthetic(@NotNull final String sourceFileName) {
        return new Synthetic(JvmLineMap.requireSourceFileName(sourceFileName));
    }

    /**
     * Creates a mapper from physical lines in one root or included display unit.
     *
     * <p>The mapper resolves expansion provenance to an editable display span and accepts only the selected unit. A JVM
     * line maps to that physical line's complete content span, independently of mark order. The class-file source name
     * is the unit name after its final slash or backslash; when that suffix is empty, the complete unit name is used.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=directLines :
     * final SourceMap sources = SourceMap.create();
     * final SourceUnit unit = sources.addRoot(SourceText.of("src/guest.g", "first\nsecond\n"));
     * final LineMapper lines = LineMapper.direct(sources, unit.id());
     * final EmittedClass emitted = JvmEmitter.defaults().emit(
     *         ClassDesc.of("example.DirectLines"), lines, classBuilder -> classBuilder.withMethodBody(
     *                 "run", MethodTypeDesc.of(ConstantDescs.CD_void),
     *                 ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
     *                     lines.mark(code, unit.span(8, 10));
     *                     code.return_();
     *                 })).emittedOrThrow();
     * final Span mapped = Objects.requireNonNull(emitted.lineMap().spanOf(2));
     * return emitted.lineMap().sourceFileName() + " " + mapped.start() + ".." + mapped.end();
     * }
     * <!-- @formatter:on -->
     *
     * @param sources the source lineage used for display-provenance resolution
     * @param unit the editable root or included source unit to bind
     * @return a fresh stateful mapper for one class
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code unit} is unknown, removed or not editable, or its derived source-file
     *         name is empty or longer than 65,535 modified UTF-8 bytes
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static LineMapper direct(@NotNull final SourceMap sources, @NotNull final SourceId unit) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(unit, "unit");
        final SourceUnit selected = sources.unit(unit);
        if (!selected.isEditable()) {
            throw new IllegalArgumentException(
                    "unit " + unit + " is not editable: direct line mapping needs a root or included unit");
        }
        final String unitName = selected.name();
        final int separator = Math.max(unitName.lastIndexOf('/'), unitName.lastIndexOf('\\'));
        final String sourceFileName = separator >= 0 && separator + 1 < unitName.length()
                ? unitName.substring(separator + 1)
                : unitName;
        return new Direct(JvmLineMap.requireSourceFileName(sourceFileName), sources, selected);
    }

    /**
     * Returns the shared strategy that emits no source-line metadata of its own.
     *
     * @return the shared stateless mapper
     */
    @NotNull
    @Contract(pure = true)
    static LineMapper none() {
        return None.INSTANCE;
    }

    /**
     * Marks the current bytecode position as originating at a source span.
     *
     * <p>Stateful strategies require a bound, unfinished emission and a code builder belonging to that class. Synthetic
     * mapping reuses an identifier for an equal span; direct mapping reuses the physical line. Consecutive equal lines
     * cost no class-file entry because the JDK writer deduplicates them. A mark must precede the instruction it
     * describes; a mark after the final instruction that writes a new line entry fails read-back with {@code AN0727}.
     *
     * <p>The 65,536th distinct synthetic span fails emission with {@code AN0723}; a direct physical line above 65,535
     * fails with {@code AN0724}; and a direct span resolving outside the bound unit fails with {@code AN0725}. These
     * failures are sticky and every later mark throws the same internal abort. The no-line strategy validates arguments
     * and otherwise has no effect.
     *
     * @param code the method body or nested block currently being built
     * @param span the originating source span
     * @throws NullPointerException if {@code code} or {@code span} is {@code null}
     * @throws IllegalStateException if a stateful mapper is not inside its bound unfinished emission
     * @throws IllegalArgumentException if {@code code} belongs to another class, or a direct display span lies outside
     *         the bound unit text
     */
    void mark(@NotNull final CodeBuilder code, @NotNull final Span span);

    /**
     * Selects the package-private recorder for an exhaustive permitted strategy.
     *
     * @param mapper the public strategy value
     * @return its internal state, or {@code null} for the no-line strategy
     */
    @Nullable
    private static LineSession sessionOf(@NotNull final LineMapper mapper) {
        return switch (mapper) {
            case Synthetic synthetic -> synthetic.recorder;
            case Direct direct -> direct.recorder;
            case None ignored -> null;
        };
    }

    /**
     * Implements exact-span synthetic identifiers for one class emission.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Synthetic implements LineMapper {

        /**
         * Default source-file spelling visible in ordinary JVM stack traces.
         */
        @NotNull
        public static final String DEFAULT_SOURCE_FILE = "<generated>";

        /**
         * Internal lifecycle and mapping state.
         */
        @NotNull
        private final SyntheticRecorder recorder;

        static {
            LineSessions.install(LineMapper::sessionOf);
        }

        /**
         * Creates one mapper around a fresh recorder.
         *
         * @param sourceFileName the validated exact class-file source name
         */
        private Synthetic(@NotNull final String sourceFileName) {
            this.recorder = new SyntheticRecorder(sourceFileName);
        }

        /**
         * Assigns or reuses a synthetic identifier and writes it at the current bytecode position.
         *
         * @param code the method body or nested block currently being built
         * @param span the exact source span represented by the instruction that follows
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalStateException if mapping occurs outside the bound unfinished emission
         * @throws IllegalArgumentException if {@code code} belongs to another class
         */
        @Override
        public void mark(@NotNull final CodeBuilder code, @NotNull final Span span) {
            this.recorder.mark(code, span);
        }

        /**
         * Returns a bounded source-like spelling including the configured source-file name.
         *
         * @return the synthetic factory spelling
         */
        @NotNull
        @Override
        public String toString() {
            return this.recorder.mapperDisplay();
        }
    }

    /**
     * Implements physical-line mapping for one editable display unit and one class emission.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Direct implements LineMapper {

        /**
         * Internal lifecycle and physical-line state.
         */
        @NotNull
        private final DirectRecorder recorder;

        static {
            LineSessions.install(LineMapper::sessionOf);
        }

        /**
         * Captures one source unit's immutable text and line map.
         *
         * @param sourceFileName the validated derived class-file source name
         * @param sources the source lineage used for provenance resolution
         * @param unit the editable source unit bound to the class
         */
        private Direct(@NotNull final String sourceFileName, @NotNull final SourceMap sources,
                       @NotNull final SourceUnit unit) {
            this.recorder = new DirectRecorder(sourceFileName, sources, unit);
        }

        /**
         * Resolves a display span and writes its physical one-based line at the current bytecode position.
         *
         * @param code the method body or nested block currently being built
         * @param span the source span whose display provenance identifies the physical line
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalStateException if mapping occurs outside the bound unfinished emission
         * @throws IllegalArgumentException if {@code code} belongs to another class or the display span is out of
         *         bounds
         */
        @Override
        public void mark(@NotNull final CodeBuilder code, @NotNull final Span span) {
            this.recorder.mark(code, span);
        }

        /**
         * Returns a bounded source-like spelling including the bound source id.
         *
         * @return the direct factory spelling
         */
        @NotNull
        @Override
        public String toString() {
            return this.recorder.mapperDisplay();
        }
    }

    /**
     * Implements the shared no-line strategy without retaining emission state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class None implements LineMapper {

        /**
         * Shared stateless mapper.
         */
        @NotNull
        private static final None INSTANCE = new None();

        /**
         * Prevents construction outside the enclosing strategy.
         */
        private None() {
        }

        /**
         * Validates a mark and deliberately emits no line-number instruction.
         *
         * @param code the method body currently being built
         * @param span the originating source span
         * @throws NullPointerException if {@code code} or {@code span} is {@code null}
         */
        @Override
        public void mark(@NotNull final CodeBuilder code, @NotNull final Span span) {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the source-like spelling of the singleton factory.
         *
         * @return {@code LineMapper.none()}
         */
        @NotNull
        @Override
        public String toString() {
            return "LineMapper.none()";
        }
    }
}
