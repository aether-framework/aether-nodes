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
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Discovers directly declared diagnostic-code enums from compiled class files.
 *
 * <p>A matching class carries {@code ACC_ENUM}, directly extends {@code java/lang/Enum} and directly names
 * {@value #DIAGNOSTIC_CODE} in its interface table. The registry requires framework code enums to implement that
 * interface directly. An indirect implementation is intentionally not a discovery candidate: the source-presence rule
 * reports it when it has an allocation, while an unallocated indirect implementation is outside registry coverage.
 * The source-based counterpart is {@code JavadocStyleTest.declaredDiagnosticCodes}; both scans remain separate because
 * one checks loadable compiled classes while the other validates source JavaDoc. The stateless utility is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassFile
 */
public final class CodeEnums {

    /**
     * Internal name of the diagnostic-code interface recorded in class files.
     */
    public static final String DIAGNOSTIC_CODE =
            "de/splatgames/aether/nodes/diagnostic/code/DiagnosticCode";

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private CodeEnums() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses class files and retains direct diagnostic-code enum declarations in input order.
     *
     * <p>Malformed class files and declared-name/path mismatches become findings and are omitted. File read failures
     * are operational errors and therefore throw rather than becoming architecture findings.
     *
     * @param classes compiled classes to inspect in deterministic order
     * @param findings destination for malformed-file and name-mismatch findings
     * @return fresh unmodifiable list retaining matching input order
     * @throws NullPointerException if an argument or class entry is {@code null}
     * @throws UncheckedIOException if a class file cannot be read
     */
    @NotNull
    public static @Unmodifiable List<CompiledClass> discover(@NotNull final List<CompiledClass> classes,
                                                              @NotNull final Findings findings) {
        final List<CompiledClass> copiedClasses = List.copyOf(Objects.requireNonNull(classes, "classes"));
        Objects.requireNonNull(findings, "findings");
        final List<CompiledClass> result = new ArrayList<>();
        for (final CompiledClass compiled : copiedClasses) {
            final byte[] bytes;
            try {
                bytes = Files.readAllBytes(compiled.path());
            } catch (final IOException exception) {
                throw new UncheckedIOException("cannot read " + compiled.relativePath(), exception);
            }
            try {
                final ClassModel model = ClassFile.of().parse(bytes);
                if (!isDiagnosticCodeEnum(model)) {
                    continue;
                }
                final String declared = model.thisClass().asInternalName().replace('/', '.');
                if (!declared.equals(compiled.binaryName())) {
                    findings.add(compiled.relativePath(), 0,
                            "declares " + declared + " but its path names " + compiled.binaryName());
                    continue;
                }
                result.add(compiled);
            } catch (final IllegalArgumentException exception) {
                findings.add(compiled.relativePath(), 0,
                        "cannot be parsed as a class file: " + exception.getMessage());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Tests the class-file flags, direct superclass and direct interface table.
     *
     * @param model lazily parsed class model
     * @return {@code true} for a direct diagnostic-code enum declaration
     */
    private static boolean isDiagnosticCodeEnum(@NotNull final ClassModel model) {
        if ((model.flags().flagsMask() & ClassFile.ACC_ENUM) == 0) {
            return false;
        }
        final boolean enumSuperclass = model.superclass()
                .map(entry -> "java/lang/Enum".equals(entry.asInternalName()))
                .orElse(false);
        if (!enumSuperclass) {
            return false;
        }
        return model.interfaces().stream()
                .anyMatch(entry -> DIAGNOSTIC_CODE.equals(entry.asInternalName()));
    }
}
