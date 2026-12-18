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

import de.splatgames.aether.nodes.jvm.JvmEmitFailure;
import de.splatgames.aether.nodes.jvm.internal.LineAbort;
import de.splatgames.aether.nodes.jvm.internal.LineSession;
import de.splatgames.aether.nodes.jvm.internal.LineSessions;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Objects;
import java.util.SortedMap;

import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies direct physical-line mapping, provenance selection and representable limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectMapperTest {

    @Test
    @DisplayName("direct mapping recognizes CRLF, CR and LF and maps end-of-text to the final line")
    void mapsPhysicalLinesAndEndOfText() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("mixed.g", "a\r\nb\rc\nd"));
        final LineMapper mapper = LineMapper.direct(sources, unit.id());
        final LineSession session = bind(mapper, ClassDesc.of("p.Mixed"));

        ClassFile.of().build(ClassDesc.of("p.Mixed"), classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        final int[] offsets = {0, 3, 5, 7, 8};
                        for (final int offset : offsets) {
                            mapper.mark(code, unit.span(offset, offset));
                            code.nop();
                        }
                        code.return_();
                    });
        });
        final SortedMap<Integer, Span> entries = session.finish();

        assertThat(entries).containsExactly(
                org.assertj.core.data.MapEntry.entry(1, unit.span(0, 1)),
                org.assertj.core.data.MapEntry.entry(2, unit.span(3, 4)),
                org.assertj.core.data.MapEntry.entry(3, unit.span(5, 6)),
                org.assertj.core.data.MapEntry.entry(4, unit.span(7, 8)));
    }

    @Test
    @DisplayName("direct map entries cover complete line content independently of the marked column")
    void recordsLineContentSpan() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("columns.g", "ab\ncd"));
        final LineMapper mapper = LineMapper.direct(sources, unit.id());
        final LineSession session = bind(mapper, ClassDesc.of("p.Columns"));

        ClassFile.of().build(ClassDesc.of("p.Columns"), classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        mapper.mark(code, unit.span(4, 5));
                        code.return_();
                    });
        });

        assertThat(session.finish()).containsExactly(
                org.assertj.core.data.MapEntry.entry(2, Span.of(unit.id(), 3, 5)));
    }

    @Test
    @DisplayName("line 65535 is accepted and line 65536 produces a sticky range abort")
    void enforcesDirectLineLimit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("big.g", "\n".repeat(65_535) + "x"));
        final LineMapper mapper = LineMapper.direct(sources, unit.id());
        final LineSession session = bind(mapper, ClassDesc.of("p.Big"));
        final LineAbort[] observed = new LineAbort[2];

        ClassFile.of().build(ClassDesc.of("p.Big"), classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        mapper.mark(code, unit.span(65_534, 65_534));
                        code.nop();
                        observed[0] = assertThrows(
                                LineAbort.class, () -> mapper.mark(code, unit.span(65_535, 65_536)));
                        observed[1] = assertThrows(
                                LineAbort.class, () -> mapper.mark(code, unit.span(0, 0)));
                        code.return_();
                    });
        });

        assertAll(
                () -> assertThat(observed[0]).isSameAs(observed[1]),
                () -> assertThat(observed[0].failure()).isSameAs(JvmEmitFailure.LINE_OUT_OF_RANGE),
                () -> assertThat(observed[0].diagnostic().message().toPlainString())
                        .isEqualTo("line 65536 of big.g exceeds the class-file line number limit of 65535"),
                () -> assertThat(session.finish()).containsKey(65_535));
    }

    @Test
    @DisplayName("an expansion maps to its editable call-site line")
    void mapsExpansionToCallSite() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.g", "a\nb"));
        final SourceUnit expansion = addExpansion(sources, root.span(2, 3), root.span(2, 3), "expanded");
        final LineMapper mapper = LineMapper.direct(sources, root.id());
        final LineSession session = bind(mapper, ClassDesc.of("p.Expansion"));

        ClassFile.of().build(ClassDesc.of("p.Expansion"), classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        mapper.mark(code, expansion.span());
                        code.return_();
                    });
        });

        assertThat(session.finish()).containsExactly(
                org.assertj.core.data.MapEntry.entry(2, root.span(2, 3)));
    }

    @Test
    @DisplayName("a live foreign unit and an unknown unit produce foreign-unit failures with stable names")
    void rejectsForeignAndUnknownUnits() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.g", "x"));
        final SourceUnit other = sources.addRoot(SourceText.of("other.g", "y"));

        final LineAbort live = markForAbort(sources, root, other.span(), ClassDesc.of("p.Live"));
        final LineAbort unknown = markForAbort(
                sources, root, Span.of(999, 0, 0), ClassDesc.of("p.Unknown"));

        assertAll(
                () -> assertThat(live.failure()).isSameAs(JvmEmitFailure.FOREIGN_UNIT),
                () -> assertThat(live.diagnostic().message().toPlainString())
                        .isEqualTo("code from other.g cannot be line-mapped directly into a class bound to root.g"),
                () -> assertThat(unknown.diagnostic().message().toPlainString())
                        .isEqualTo("code from #999 cannot be line-mapped directly into a class bound to root.g"));
    }

    @Test
    @DisplayName("an editable included unit remains foreign when direct mapping is bound to its root")
    void rejectsIncludedUnitOutsideBoundRoot() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.g", "x"));
        final SourceUnit included = sources.addIncluded(
                root.span(), SourceText.of("included.g", "y"), ResourceId.virtual("included"));

        final LineAbort abort = markForAbort(sources, root, included.span(), ClassDesc.of("p.Included"));

        assertAll(
                () -> assertThat(abort.failure()).isSameAs(JvmEmitFailure.FOREIGN_UNIT),
                () -> assertThat(abort.diagnostic().message().toPlainString())
                        .isEqualTo("code from included.g cannot be line-mapped directly into a class bound to root.g"));
    }

    @Test
    @DisplayName("an out-of-bounds bound-unit span is misuse and does not poison a later valid mark")
    void rejectsOutOfBoundsWithoutStickyFailure() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("root.g", "x"));
        final LineMapper mapper = LineMapper.direct(sources, unit.id());
        final LineSession session = bind(mapper, ClassDesc.of("p.Bounds"));
        final Span outside = Span.of(unit.id(), 0, 2);

        ClassFile.of().build(ClassDesc.of("p.Bounds"), classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        assertThatIllegalArgumentException().isThrownBy(() -> mapper.mark(code, outside))
                                .withMessage("span " + outside + " lies outside unit root.g");
                        mapper.mark(code, unit.span());
                        code.return_();
                    });
        });

        assertAll(
                () -> assertThat(session.failure()).isNull(),
                () -> assertThat(session.finish()).containsKey(1));
    }

    /**
     * Binds one mapper through its internal session for a raw class-file builder test.
     *
     * @param mapper the fresh direct mapper
     * @param owner the nominal owner used for diagnostics
     * @return the bound session
     */
    @NotNull
    private static LineSession bind(@NotNull final LineMapper mapper, @NotNull final ClassDesc owner) {
        final LineSession session = Objects.requireNonNull(LineSessions.of(mapper));
        session.bind(owner);
        return session;
    }

    /**
     * Marks one span and returns the expected sticky abort after completing the raw class body.
     *
     * @param sources source lineage containing the bound unit
     * @param bound editable unit bound to direct mapping
     * @param span span expected to resolve outside {@code bound}
     * @param owner unique class name
     * @return the captured foreign-unit abort
     */
    @NotNull
    private static LineAbort markForAbort(@NotNull final SourceMap sources, @NotNull final SourceUnit bound,
                                          @NotNull final Span span, @NotNull final ClassDesc owner) {
        final LineMapper mapper = LineMapper.direct(sources, bound.id());
        final LineSession session = bind(mapper, owner);
        final LineAbort[] observed = new LineAbort[1];
        ClassFile.of().build(owner, classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        observed[0] = assertThrows(LineAbort.class, () -> mapper.mark(code, span));
                        code.return_();
                    });
        });
        session.finish();
        return Objects.requireNonNull(observed[0]);
    }

    /**
     * Adds one text-layout expansion with one equal-length argument segment.
     *
     * @param map the lineage receiving the expansion
     * @param callSite the expansion call site
     * @param spelling the copied argument spelling
     * @param name the output text name
     * @return the new expanded unit
     */
    @NotNull
    private static SourceUnit addExpansion(@NotNull final SourceMap map, @NotNull final Span callSite,
                                           @NotNull final Span spelling, @NotNull final String name) {
        return map.beginExpansion(callSite, name, ExpansionKind.OTHER)
                .appendCopied(spelling, SegmentRole.ARGUMENT)
                .finish();
    }
}
