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
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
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
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies synthetic identifier allocation and recorder lifecycle boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntheticMapperTest {

    @Test
    @DisplayName("synthetic ids follow first-mark order and equal spans reuse an id")
    void allocatesStableIds() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "ab"));
        final Span first = unit.span(0, 1);
        final Span second = unit.span(1, 2);
        final LineMapper mapper = LineMapper.synthetic();
        final LineSession session = Objects.requireNonNull(LineSessions.of(mapper));
        session.bind(ClassDesc.of("p.Ids"));

        ClassFile.of().build(ClassDesc.of("p.Ids"), classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        mapper.mark(code, first);
                        code.nop();
                        mapper.mark(code, second);
                        code.nop();
                        mapper.mark(code, first);
                        code.return_();
                    });
        });
        final SortedMap<Integer, Span> entries = session.finish();

        assertThat(entries).containsExactly(
                org.assertj.core.data.MapEntry.entry(1, first),
                org.assertj.core.data.MapEntry.entry(2, second));
    }

    @Test
    @DisplayName("finish ends marking, is idempotent and second bind names the first owner")
    void enforcesFinishedAndSingleOwnerLifecycle() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final Span span = unit.span(0, 1);
        final LineMapper mapper = LineMapper.synthetic();
        final LineSession session = Objects.requireNonNull(LineSessions.of(mapper));
        final ClassDesc owner = ClassDesc.of("p.First");
        session.bind(owner);

        ClassFile.of().build(owner, classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        mapper.mark(code, span);
                        final SortedMap<Integer, Span> firstFinish = session.finish();
                        final SortedMap<Integer, Span> secondFinish = session.finish();
                        assertAll(
                                () -> assertThat(firstFinish).containsEntry(1, span),
                                () -> assertThat(secondFinish).isEqualTo(firstFinish).isNotSameAs(firstFinish),
                                () -> assertThatIllegalStateException().isThrownBy(() -> mapper.mark(code, span))
                                        .withMessage("LineMapper.synthetic() already finished; "
                                                + "create one mapper per class"));
                        code.return_();
                    });
        });

        assertThatIllegalArgumentException().isThrownBy(() -> session.bind(ClassDesc.of("p.Second")))
                .withMessage("LineMapper.synthetic(\"<generated>\") was already used for class p.First");
    }

    @Test
    @DisplayName("a code builder from another class is rejected by constant-pool identity")
    void rejectsForeignConstantPool() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final Span span = unit.span(0, 1);
        final LineMapper mapper = LineMapper.synthetic();
        final LineSession session = Objects.requireNonNull(LineSessions.of(mapper));
        final ClassDesc owner = ClassDesc.of("p.Owner");
        session.bind(owner);

        ClassFile.of().build(owner, classBuilder -> {
            session.attach(classBuilder.constantPool());
            ClassFile.of().build(ClassDesc.of("p.Foreign"), foreignBuilder -> foreignBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        assertThatIllegalArgumentException().isThrownBy(() -> mapper.mark(code, span))
                                .withMessage("code belongs to another class than p.Owner");
                        code.return_();
                    }));
        });
        session.finish();
    }

    @Test
    @DisplayName("the 65536th distinct span produces one sticky line-table overflow abort")
    void rejectsSyntheticOverflowWithStickyAbort() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x".repeat(65_536)));
        final LineMapper mapper = LineMapper.synthetic();
        final LineSession session = Objects.requireNonNull(LineSessions.of(mapper));
        final ClassDesc owner = ClassDesc.of("p.Overflow");
        final LineAbort[] observed = new LineAbort[2];
        session.bind(owner);

        ClassFile.of().build(owner, classBuilder -> {
            session.attach(classBuilder.constantPool());
            classBuilder.withMethodBody(
                    "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        for (int index = 0; index < 65_535; index++) {
                            mapper.mark(code, unit.span(index, index + 1));
                        }
                        observed[0] = assertThrows(
                                LineAbort.class, () -> mapper.mark(code, unit.span(65_535, 65_536)));
                        observed[1] = assertThrows(LineAbort.class, () -> mapper.mark(code, unit.span(0, 1)));
                        code.return_();
                    });
        });
        final SortedMap<Integer, Span> entries = session.finish();

        assertAll(
                () -> assertThat(observed[0]).isSameAs(observed[1]),
                () -> assertThat(observed[0].failure()).isSameAs(JvmEmitFailure.LINE_TABLE_OVERFLOW),
                () -> assertThat(observed[0].diagnostic().code().id()).isEqualTo("AN0723"),
                () -> assertThat(entries).hasSize(65_535),
                () -> assertThat(entries.get(65_535)).isEqualTo(unit.span(65_534, 65_535)));
    }
}
