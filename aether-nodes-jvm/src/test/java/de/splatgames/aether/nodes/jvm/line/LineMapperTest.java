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
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.attribute.LineNumberTableAttribute;
import java.lang.classfile.attribute.SourceFileAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Arrays;

import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies factories and the closed synthetic, direct and no-line strategy set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineMapperTest {

    @Test
    @DisplayName("the sealed strategy permits Synthetic, Direct and None in declaration order")
    void hasFrozenPermittedSet() {
        assertThat(Arrays.asList(LineMapper.class.getPermittedSubclasses()))
                .containsExactly(LineMapper.Synthetic.class, LineMapper.Direct.class, LineMapper.None.class);
    }

    @Test
    @DisplayName("synthetic creates fresh default mappers with bounded spellings")
    void createsFreshSyntheticMappers() {
        final LineMapper first = LineMapper.synthetic();
        final LineMapper second = LineMapper.synthetic();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first).isInstanceOf(LineMapper.Synthetic.class),
                () -> assertThat(first).hasToString("LineMapper.synthetic(\"<generated>\")"),
                () -> assertThat(LineMapper.Synthetic.DEFAULT_SOURCE_FILE).isEqualTo("<generated>"));
    }

    @Test
    @DisplayName("synthetic validates modified UTF-8 source-file names at the class-file limit")
    void validatesSyntheticSourceFileName() {
        final String maximum = "a".repeat(65_535);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> LineMapper.synthetic(null))
                        .withMessage("sourceFileName"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> LineMapper.synthetic(""))
                        .withMessage("sourceFileName must not be empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> LineMapper.synthetic("a".repeat(65_536)))
                        .withMessage("sourceFileName is longer than 65535 modified UTF-8 bytes: 65536"),
                () -> assertThat(LineMapper.synthetic(maximum)).isInstanceOf(LineMapper.Synthetic.class));
    }

    @Test
    @DisplayName("direct validates arguments, liveness and editability")
    void validatesDirectUnit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.g", "x"));
        final SourceUnit synthetic = sources.addSynthetic(
                SourceText.of("generated", "x"), "generated", root.span(0, 1));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> LineMapper.direct(null, root.id()))
                        .withMessage("sources"),
                () -> assertThatNullPointerException().isThrownBy(() -> LineMapper.direct(sources, null))
                        .withMessage("unit"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LineMapper.direct(sources, SourceId.of(999)))
                        .withMessageContaining("unknown source unit"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> LineMapper.direct(sources, synthetic.id()))
                        .withMessage("unit " + synthetic.id()
                                + " is not editable: direct line mapping needs a root or included unit"));
    }

    @Test
    @DisplayName("direct derives portable source-file basenames and preserves empty suffixes as whole names")
    void derivesDirectSourceFileNames() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit slash = sources.addRoot(SourceText.of("dir/main.g", "x"));
        final SourceUnit backslash = sources.addRoot(SourceText.of("a\\b.g", "x"));
        final SourceUnit trailing = sources.addRoot(SourceText.of("dir/", "x"));

        final LineSession slashSession = LineSessions.of(LineMapper.direct(sources, slash.id()));
        final LineSession backslashSession = LineSessions.of(LineMapper.direct(sources, backslash.id()));
        final LineSession trailingSession = LineSessions.of(LineMapper.direct(sources, trailing.id()));

        assertAll(
                () -> assertThat(slashSession).isNotNull()
                        .extracting(LineSession::sourceFileName).isEqualTo("main.g"),
                () -> assertThat(backslashSession).isNotNull()
                        .extracting(LineSession::sourceFileName).isEqualTo("b.g"),
                () -> assertThat(trailingSession).isNotNull()
                        .extracting(LineSession::sourceFileName).isEqualTo("dir/"),
                () -> assertThat(LineMapper.direct(sources, slash.id()))
                        .hasToString("LineMapper.direct(" + slash.id() + ")"));
    }

    @Test
    @DisplayName("direct rejects an empty unit name")
    void rejectsEmptyDirectSourceFileName() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("", "x"));

        assertThatIllegalArgumentException().isThrownBy(() -> LineMapper.direct(sources, root.id()))
                .withMessage("sourceFileName must not be empty");
    }

    @Test
    @DisplayName("stateful strategies validate null marks before reporting an unbound lifecycle")
    void validatesStatefulMarksBeforeLifecycle() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.g", "x"));
        final Span span = unit.span(0, 1);
        final LineMapper mapper = LineMapper.synthetic();

        assertThatNullPointerException().isThrownBy(() -> mapper.mark(null, span)).withMessage("code");
        ClassFile.of().build(ClassDesc.of("p.Unbound"), classBuilder -> classBuilder.withMethodBody(
                "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                    assertThatNullPointerException().isThrownBy(() -> mapper.mark(code, null)).withMessage("span");
                    assertThatIllegalStateException().isThrownBy(() -> mapper.mark(code, span))
                            .withMessage("LineMapper.synthetic() is not bound to an emission; pass it to "
                                    + "JvmEmitter.emit and mark inside the class body");
                    code.return_();
                }));
    }

    @Test
    @DisplayName("none returns one stateless mapper with a bounded spelling")
    void returnsSharedNoneMapper() {
        assertAll(
                () -> assertThat(LineMapper.none()).isSameAs(LineMapper.none()),
                () -> assertThat(LineMapper.none()).isInstanceOf(LineMapper.None.class),
                () -> assertThat(LineMapper.none()).hasToString("LineMapper.none()"));
    }

    @Test
    @DisplayName("none validates marks and emits no source attributes")
    void emitsNoSourceAttributes() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.jvm", "x"));
        final Span span = unit.span(0, 1);
        final LineMapper mapper = LineMapper.none();

        assertThatNullPointerException().isThrownBy(() -> mapper.mark(null, span)).withMessage("code");
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("p.NoLines"), classBuilder ->
                classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            assertThatNullPointerException().isThrownBy(() -> mapper.mark(code, null))
                                    .withMessage("span");
                            mapper.mark(code, span);
                            code.return_();
                        }));
        final ClassModel model = ClassFile.of().parse(bytes);
        final CodeAttribute code = model.methods().getFirst().findAttribute(java.lang.classfile.Attributes.code())
                .orElseThrow();

        assertAll(
                () -> assertThat(model.attributes()).noneMatch(SourceFileAttribute.class::isInstance),
                () -> assertThat(code.attributes()).noneMatch(LineNumberTableAttribute.class::isInstance));
    }
}
