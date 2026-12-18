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

package de.splatgames.aether.nodes.jvm.internal;

import de.splatgames.aether.nodes.jvm.line.JvmLineMap;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.AttributeMapper;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.BufWriter;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassReader;
import java.lang.classfile.CustomAttribute;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.attribute.LineNumberInfo;
import java.lang.classfile.attribute.SourceFileAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line-table read-back guards and source attribution helpers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineTablesTest {

    @Test
    @DisplayName("writtenSourceFile distinguishes absent, empty and present attributes")
    void readsWrittenSourceFile() {
        final ClassModel absent = modelWithSourceFile(null, "p.Absent");
        final ClassModel empty = modelWithSourceFile("", "p.Empty");
        final ClassModel present = modelWithSourceFile("guest.g", "p.Present");

        assertAll(
                () -> assertThat(LineTables.writtenSourceFile(absent)).isNull(),
                () -> assertThat(LineTables.writtenSourceFile(empty)).isNull(),
                () -> assertThat(LineTables.writtenSourceFile(present)).isEqualTo("guest.g"));
    }

    @Test
    @DisplayName("a line recorded at code length is reported as trailing")
    void reportsTrailingLineNumber() {
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("p.Trailing"), classBuilder ->
                classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.return_().lineNumber(7)));
        final LineTables.Problem problem = LineTables.problem(ClassFile.of().parse(bytes));

        assertThat(problem).isEqualTo(new LineTables.Problem(
                "m()void",
                "line number 7 of method m()void is recorded after the method's last instruction",
                7));
    }

    @Test
    @DisplayName("an empty table on maximal code length is reported as a truncated entry count")
    void reportsTruncatedLineNumberCount() {
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("p.Truncated"), classBuilder ->
                classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            for (int index = 0; index < 65_534; index++) {
                                code.lineNumber((index & 1) + 1).nop();
                            }
                            code.lineNumber(1).return_().lineNumber(2);
                        }));
        final LineTables.Problem problem = LineTables.problem(ClassFile.of().parse(bytes));

        assertThat(problem).isEqualTo(new LineTables.Problem(
                "m()void",
                "the line number table of method m()void has more than 65535 entries",
                -1));
    }

    @Test
    @DisplayName("an in-code table on maximal code length is accepted")
    void acceptsMaximalCodeWithRepresentableTable() {
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("p.Valid"), classBuilder ->
                classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            code.lineNumber(1);
                            for (int index = 0; index < 65_534; index++) {
                                code.nop();
                            }
                            code.return_();
                        }));

        assertThat(LineTables.problem(ClassFile.of().parse(bytes))).isNull();
    }

    @Test
    @DisplayName("firstSpan chooses the lowest program counter across written line tables")
    void findsFirstMappedSpanAcrossMultipleTables() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "ab"));
        final Span later = unit.span(0, 1);
        final Span first = unit.span(1, 2);
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("p.Tables"), classBuilder ->
                classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            code.nop();
                            code.lineNumber(2).nop();
                            code.with(new ExtraLineNumberTable(List.of(LineNumberInfo.of(2, 1))));
                            code.return_();
                        }));
        final MethodModel method = ClassFile.of().parse(bytes).methods().getFirst();
        final CodeAttribute code = method.findAttribute(Attributes.code()).orElseThrow();
        final JvmLineMap map = JvmLineMap.of("guest.g", Map.of(1, later, 2, first));

        assertAll(
                () -> assertThat(code.findAttributes(Attributes.lineNumberTable()))
                        .extracting(table -> table.lineNumbers().getFirst().startPc())
                        .containsExactly(2, 1),
                () -> assertThat(LineTables.firstSpan(method, map)).isEqualTo(first));
    }

    @Test
    @DisplayName("firstSpan is absent for methods without code, tables or reverse mappings")
    void returnsNullWithoutUsableMapping() {
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("p.AbsentMapping"), classBuilder -> {
            classBuilder.withMethod(
                    "nativeMethod", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_NATIVE,
                    _ -> {
                    });
            classBuilder.withMethodBody(
                    "plain", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                    code -> code.return_());
            classBuilder.withMethodBody(
                    "unmapped", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                    code -> code.lineNumber(7).return_());
        });
        final ClassModel model = ClassFile.of().parse(bytes);

        assertAll(
                () -> assertThat(LineTables.firstSpan(model.methods().get(0), JvmLineMap.empty())).isNull(),
                () -> assertThat(LineTables.firstSpan(model.methods().get(1), JvmLineMap.empty())).isNull(),
                () -> assertThat(LineTables.firstSpan(model.methods().get(2), JvmLineMap.empty())).isNull());
    }

    @Test
    @DisplayName("methodDisplay uses the method name and display descriptor")
    void displaysMethod() {
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("p.Display"), classBuilder ->
                classBuilder.withMethodBody(
                        "m", MethodTypeDesc.of(CD_int, CD_int), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.iconst_0().ireturn()));

        assertThat(LineTables.methodDisplay(ClassFile.of().parse(bytes).methods().getFirst()))
                .isEqualTo("m(int)int");
    }

    /**
     * Builds and parses a minimal class with an optional exact source-file value.
     *
     * @param sourceFile source-file value, or {@code null} for no attribute
     * @param binaryName unique valid binary class name
     * @return the parsed class model
     */
    @NotNull
    private static ClassModel modelWithSourceFile(@Nullable final String sourceFile,
                                                  @NotNull final String binaryName) {
        final byte[] bytes = ClassFile.of().build(ClassDesc.of(binaryName), classBuilder -> {
            classBuilder.withSuperclass(ConstantDescs.CD_Object);
            if (sourceFile != null) {
                classBuilder.with(SourceFileAttribute.of(sourceFile));
            }
        });
        return ClassFile.of().parse(bytes);
    }

    /**
     * Class-file mapper that writes an additional standard-named line-number table for the read-back fixture.
     */
    @NotNull
    private static final AttributeMapper<ExtraLineNumberTable> EXTRA_LINE_NUMBER_TABLE =
            new ExtraLineNumberTableMapper();

    /**
     * Represents a second {@code LineNumberTable} supplied directly to a code builder.
     *
     * <p>The public class-file API intentionally accepts one ordinary line-number table through line
     * pseudo-instructions. This custom attribute uses the same standard attribute name to create the multiple-table
     * model that a class reader must handle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExtraLineNumberTable extends CustomAttribute<ExtraLineNumberTable> {

        /**
         * Owned line-number entries for this one additional table.
         */
        @NotNull
        private final List<LineNumberInfo> lines;

        /**
         * Stores one immutable table payload.
         *
         * @param lines entries in their class-file order
         */
        private ExtraLineNumberTable(@NotNull final List<LineNumberInfo> lines) {
            super(EXTRA_LINE_NUMBER_TABLE);
            this.lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        }

        /**
         * Returns the entries to write into this table.
         *
         * @return immutable line-number entries
         */
        @NotNull
        private List<LineNumberInfo> lines() {
            return this.lines;
        }
    }

    /**
     * Serializes the additional table entirely through the public class-file API.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExtraLineNumberTableMapper implements AttributeMapper<ExtraLineNumberTable> {

        /**
         * Returns the standard attribute name so the normal reader produces a line-number table model.
         *
         * @return {@code LineNumberTable}
         */
        @Override
        @NotNull
        public String name() {
            return "LineNumberTable";
        }

        /**
         * Returns an empty fixture value because this mapper is write-only in the test.
         *
         * @param enclosing enclosing class-file element
         * @param reader class-file reader positioned at the complete class
         * @param contentOffset offset of this attribute's contents
         * @return an empty additional-table fixture
         */
        @Override
        @NotNull
        public ExtraLineNumberTable readAttribute(@NotNull final AttributedElement enclosing,
                @NotNull final ClassReader reader,
                final int contentOffset) {
            return new ExtraLineNumberTable(List.of());
        }

        /**
         * Writes one structurally valid standard line-number-table attribute.
         *
         * @param writer destination class-file buffer
         * @param attribute extra table to encode
         */
        @Override
        public void writeAttribute(@NotNull final BufWriter writer, @NotNull final ExtraLineNumberTable attribute) {
            writer.writeIndex(attribute.attributeName());
            final int lengthOffset = writer.size();
            writer.writeInt(0);
            final int contentOffset = writer.size();
            writer.writeU2(attribute.lines().size());
            for (final LineNumberInfo line : attribute.lines()) {
                writer.writeU2(line.startPc());
                writer.writeU2(line.lineNumber());
            }
            writer.patchInt(lengthOffset, 4, writer.size() - contentOffset);
        }

        /**
         * Permits this table alongside the ordinary table emitted by line pseudo-instructions.
         *
         * @return {@code true}
         */
        @Override
        public boolean allowMultiple() {
            return true;
        }

        /**
         * Reports that line table entries refer to code positions.
         *
         * @return label-dependent attribute stability
         */
        @Override
        @NotNull
        public AttributeStability stability() {
            return AttributeStability.LABELS;
        }
    }
}
