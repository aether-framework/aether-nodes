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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies class-file discovery of direct diagnostic-code enum declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeEnumsTest {

    /**
     * Common package used by synthetic module classes.
     */
    private static final String PACKAGE = "de.splatgames.aether.nodes.emit.";

    /**
     * Test-owned directory for synthetic repositories and class output.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("finds an enum that directly implements DiagnosticCode")
    void findsDirectEnumImplementingDiagnosticCode() throws IOException {
        final Repository repository = this.repository();
        this.writeClass("FakeCodes.class", classBytes(
                PACKAGE + "FakeCodes", enumFlags(), ConstantDescs.CD_Enum, true));
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "aether-nodes-emit"), findings);

        assertThat(findings.list()).isEmpty();
        assertThat(discovered).extracting(CompiledClass::binaryName).containsExactly(PACKAGE + "FakeCodes");
    }

    @Test
    @DisplayName("ignores an enum that implements DiagnosticCode only through a subinterface")
    void ignoresIndirectDiagnosticCodeEnum() throws IOException {
        final Repository repository = this.repository();
        final ClassDesc subinterface = ClassDesc.of(PACKAGE + "SubDiagnosticCode");
        this.writeClass("SubDiagnosticCode.class", classBytes(
                PACKAGE + "SubDiagnosticCode", ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                ConstantDescs.CD_Object, true));
        this.writeClass("IndirectCodes.class", enumBytesWithInterface(
                PACKAGE + "IndirectCodes", subinterface));

        assertThat(CodeEnums.discover(
                CompiledClasses.list(repository, "aether-nodes-emit"), Findings.create())).isEmpty();
    }

    @Test
    @DisplayName("ignores a synthetic enum-constant body class")
    void ignoresConstantBodyClass() throws IOException {
        final Repository repository = this.repository();
        this.writeClass("FakeCodes$1.class", classBytes(
                PACKAGE + "FakeCodes$1", enumFlags(), ClassDesc.of(PACKAGE + "FakeCodes"), false));

        assertThat(CodeEnums.discover(
                CompiledClasses.list(repository, "aether-nodes-emit"), Findings.create())).isEmpty();
    }

    @Test
    @DisplayName("ignores a non-enum implementation of DiagnosticCode")
    void ignoresNonEnumImplementation() throws IOException {
        final Repository repository = this.repository();
        this.writeClass("FakeCode.class", classBytes(
                PACKAGE + "FakeCode", classFlags(), ConstantDescs.CD_Object, true));

        assertThat(CodeEnums.discover(
                CompiledClasses.list(repository, "aether-nodes-emit"), Findings.create())).isEmpty();
    }

    @Test
    @DisplayName("ignores an enum without the DiagnosticCode interface")
    void ignoresEnumWithoutInterface() throws IOException {
        final Repository repository = this.repository();
        this.writeClass("Ordinary.class", classBytes(
                PACKAGE + "Ordinary", enumFlags(), ConstantDescs.CD_Enum, false));

        assertThat(CodeEnums.discover(
                CompiledClasses.list(repository, "aether-nodes-emit"), Findings.create())).isEmpty();
    }

    @Test
    @DisplayName("finds a nested diagnostic-code enum by its binary name")
    void findsNestedEnum() throws IOException {
        final Repository repository = this.repository();
        this.writeClass("Outer$InnerCodes.class", classBytes(
                PACKAGE + "Outer$InnerCodes", enumFlags(), ConstantDescs.CD_Enum, true));

        assertThat(CodeEnums.discover(
                CompiledClasses.list(repository, "aether-nodes-emit"), Findings.create()))
                .extracting(CompiledClass::binaryName)
                .containsExactly(PACKAGE + "Outer$InnerCodes");
    }

    @Test
    @DisplayName("reports a class file that cannot be parsed")
    void reportsUnparsableFile() throws IOException {
        final Repository repository = this.repository();
        this.writeClass("Broken.class", new byte[]{
                (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 0x45
        });
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "aether-nodes-emit"), findings);

        assertThat(discovered).isEmpty();
        assertThat(findings.list()).singleElement().asString().startsWith(
                "aether-nodes-emit/target/classes/de/splatgames/aether/nodes/emit/Broken.class: "
                        + "cannot be parsed as a class file: ");
    }

    @Test
    @DisplayName("reports when a class declaration disagrees with its output path")
    void reportsPathNameMismatch() throws IOException {
        final Repository repository = this.repository();
        this.writeClass("Z.class", classBytes("x.Y", enumFlags(), ConstantDescs.CD_Enum, true));
        final Findings findings = Findings.create();

        final List<CompiledClass> discovered = CodeEnums.discover(
                CompiledClasses.list(repository, "aether-nodes-emit"), findings);

        assertThat(discovered).isEmpty();
        assertThat(findings.list()).containsExactly(
                "aether-nodes-emit/target/classes/de/splatgames/aether/nodes/emit/Z.class: declares x.Y but its path "
                        + "names de.splatgames.aether.nodes.emit.Z");
    }

    @Test
    @DisplayName("wraps a class-file read failure with its repository-relative path")
    void reportsReadFailure() {
        final Repository repository = this.repository();
        final String relative =
                "aether-nodes-emit/target/classes/de/splatgames/aether/nodes/emit/Missing.class";
        final CompiledClass missing = new CompiledClass(
                repository.root().resolve(relative), relative, "aether-nodes-emit", PACKAGE + "Missing");

        assertThatThrownBy(() -> CodeEnums.discover(List.of(missing), Findings.create()))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("cannot read " + relative);
    }

    @Test
    @DisplayName("rejects null discovery arguments")
    void rejectsNullArguments() {
        assertThatThrownBy(() -> CodeEnums.discover(null, Findings.create()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("classes");
        assertThatThrownBy(() -> CodeEnums.discover(List.of(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("findings");
    }

    /**
     * Builds the minimal published-module repository used by one test.
     *
     * @return synthetic repository containing the emit module
     */
    @NotNull
    private Repository repository() {
        return SyntheticRepository.in(this.directory)
                .module("aether-nodes-emit")
                .build();
    }

    /**
     * Returns the flags of a public final enum declaration.
     *
     * @return class-file access mask
     */
    private static int enumFlags() {
        return ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_SUPER | ClassFile.ACC_ENUM;
    }

    /**
     * Returns the flags of a public final ordinary class declaration.
     *
     * @return class-file access mask
     */
    private static int classFlags() {
        return ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_SUPER;
    }

    /**
     * Builds a minimal class file with an optional direct diagnostic-code interface.
     *
     * @param binaryName declared binary name
     * @param flags class-file access mask
     * @param superclass direct superclass symbol
     * @param diagnosticCode whether to declare the diagnostic-code interface
     * @return complete class-file bytes
     */
    @NotNull
    private static byte[] classBytes(@NotNull final String binaryName, final int flags,
                                     @NotNull final ClassDesc superclass, final boolean diagnosticCode) {
        return ClassFile.of().build(ClassDesc.of(binaryName), builder -> {
            builder.withFlags(flags);
            builder.withSuperclass(superclass);
            if (diagnosticCode) {
                builder.withInterfaceSymbols(ClassDesc.of(CodeEnums.DIAGNOSTIC_CODE.replace('/', '.')));
            }
        });
    }

    /**
     * Builds a minimal enum class file that names an arbitrary direct interface.
     *
     * @param binaryName declared binary name
     * @param interfaceSymbol direct interface symbol
     * @return complete class-file bytes
     */
    @NotNull
    private static byte[] enumBytesWithInterface(@NotNull final String binaryName,
                                                 @NotNull final ClassDesc interfaceSymbol) {
        return ClassFile.of().build(ClassDesc.of(binaryName), builder -> builder
                .withFlags(enumFlags())
                .withSuperclass(ConstantDescs.CD_Enum)
                .withInterfaceSymbols(interfaceSymbol));
    }

    /**
     * Writes one class fixture beneath the synthetic emit output directory.
     *
     * @param fileName class-file name relative to the emit package
     * @param bytes complete fixture bytes
     * @throws IOException if directories or bytes cannot be written
     */
    private void writeClass(@NotNull final String fileName, @NotNull final byte[] bytes) throws IOException {
        final Path file = this.directory.resolve(
                "aether-nodes-emit/target/classes/de/splatgames/aether/nodes/emit/" + fileName);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }
}
