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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitResult;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.attribute.LineNumberTableAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises synthetic mapping over arbitrary bounded mark sequences.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineMapperFuzzTest {

    @FuzzTest
    void syntheticMarksRoundTrip(@NotNull final byte[] data) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("fuzz.g", "x".repeat(256)));
        final int markCount = Math.min(data.length, 200);
        final List<Span> marks = new ArrayList<>(markCount);
        final Map<Span, Integer> expectedIds = new LinkedHashMap<>();
        for (int index = 0; index < markCount; index++) {
            final int offset = Byte.toUnsignedInt(data[index]);
            final Span span = unit.span(offset, offset + 1);
            marks.add(span);
            expectedIds.computeIfAbsent(span, _ -> expectedIds.size() + 1);
        }
        final LineMapper mapper = LineMapper.synthetic("fuzz.g");

        final JvmEmitResult result = JvmEmitter.defaults().emit(
                ClassDesc.of("fuzz.Lines"), mapper, classBuilder -> classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (final Span span : marks) {
                                mapper.mark(code, span);
                                code.nop();
                            }
                            code.return_();
                        }));

        assertThat(result).isInstanceOf(JvmEmitResult.Emitted.class);
        final EmittedClass emitted = ((JvmEmitResult.Emitted) result).emitted();
        final List<Integer> expectedLines = java.util.stream.IntStream.rangeClosed(1, expectedIds.size())
                .boxed().toList();
        assertThat(emitted.lineMap().entries().keySet()).containsExactlyElementsOf(expectedLines);
        for (final Map.Entry<Span, Integer> entry : expectedIds.entrySet()) {
            assertThat(emitted.lineMap().spanOf(entry.getValue())).isEqualTo(entry.getKey());
        }

        final ClassModel model = ClassFile.of().parse(emitted.bytes());
        final CodeAttribute code = model.methods().getFirst().findAttribute(Attributes.code()).orElseThrow();
        final LineNumberTableAttribute table = code.findAttribute(Attributes.lineNumberTable()).orElse(null);
        if (marks.isEmpty()) {
            assertThat(table).isNull();
        } else {
            assertThat(table).isNotNull();
            for (final java.lang.classfile.attribute.LineNumberInfo line : table.lineNumbers()) {
                assertThat(emitted.lineMap().spanOf(line.lineNumber())).isEqualTo(marks.get(line.startPc()));
            }
        }
    }
}
