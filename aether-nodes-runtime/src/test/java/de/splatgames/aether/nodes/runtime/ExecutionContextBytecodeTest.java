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

package de.splatgames.aether.nodes.runtime;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.instruction.FieldInstruction;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins hot-path bytecode below the default HotSpot small-method inlining threshold.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionContextBytecodeTest {

    /**
     * Hook-state fields forbidden from the three size-pinned hot method bodies.
     */
    @NotNull
    private static final Set<String> HOOK_FIELDS = Set.of("hooks", "statementMode", "hookActive");

    @Test
    @DisplayName("single-step, bulk-step and statement hot paths stay below 35 bytecode bytes")
    void keepsHotPathsSmall() throws IOException {
        assertAll(
                () -> assertThat(codeLength("step", "()V")).isLessThan(35),
                () -> assertThat(codeLength("step", "(J)V")).isLessThan(35),
                () -> assertThat(codeLength(
                        "statement", "(Lde/splatgames/aether/nodes/source/Span;)V")).isLessThan(35));
    }

    @Test
    @DisplayName("single-step, bulk-step and statement hot paths do not read hook state")
    void hotPathsDoNotReadHooks() throws IOException {
        assertAll(
                () -> assertThat(fieldNames("step", "()V")).doesNotContainAnyElementsOf(HOOK_FIELDS),
                () -> assertThat(fieldNames("step", "(J)V")).doesNotContainAnyElementsOf(HOOK_FIELDS),
                () -> assertThat(fieldNames(
                        "statement", "(Lde/splatgames/aether/nodes/source/Span;)V"))
                        .doesNotContainAnyElementsOf(HOOK_FIELDS));
    }

    /**
     * Reads the compiled context class and finds one method's code length by exact name and descriptor.
     *
     * @param name the JVM method name
     * @param descriptor the JVM method descriptor
     * @return the method's code-array length
     * @throws IOException if the compiled class resource cannot be read
     * @throws IllegalStateException if no matching method or code attribute exists
     */
    private static int codeLength(@NotNull final String name, @NotNull final String descriptor) throws IOException {
        return code(name, descriptor).codeLength();
    }

    /**
     * Collects field names referenced by one exact method body.
     *
     * @param name the JVM method name
     * @param descriptor the JVM method descriptor
     * @return field names in bytecode order
     * @throws IOException if the compiled class resource cannot be read
     * @throws IllegalStateException if no matching method or code attribute exists
     */
    @NotNull
    private static List<String> fieldNames(@NotNull final String name,
            @NotNull final String descriptor) throws IOException {
        final List<String> names = new ArrayList<>();
        for (final CodeElement element : code(name, descriptor).elementList()) {
            if (element instanceof FieldInstruction field) {
                names.add(field.name().stringValue());
            }
        }
        return names;
    }

    /**
     * Reads one exact method body from the compiled context class.
     *
     * @param name the JVM method name
     * @param descriptor the JVM method descriptor
     * @return matching code model
     * @throws IOException if the compiled class resource cannot be read
     * @throws IllegalStateException if no matching method or code attribute exists
     */
    @NotNull
    private static CodeAttribute code(@NotNull final String name, @NotNull final String descriptor) throws IOException {
        try (InputStream input = Objects.requireNonNull(
                ExecutionContext.class.getResourceAsStream("ExecutionContext.class"), "ExecutionContext.class")) {
            final ClassModel model = ClassFile.of().parse(input.readAllBytes());
            for (final MethodModel method : model.methods()) {
                if (method.methodName().stringValue().equals(name)
                        && method.methodType().stringValue().equals(descriptor)) {
                    return method.findAttribute(Attributes.code())
                            .orElseThrow(() -> new IllegalStateException("method has no code: " + name + descriptor));
                }
            }
        }
        throw new IllegalStateException("method not found: " + name + descriptor);
    }
}
