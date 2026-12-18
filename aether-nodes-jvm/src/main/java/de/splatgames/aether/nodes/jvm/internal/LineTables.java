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
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.attribute.LineNumberInfo;
import java.lang.classfile.attribute.LineNumberTableAttribute;
import java.lang.classfile.attribute.SourceFileAttribute;
import java.util.Objects;

/**
 * Reads source and line metadata back from a completed class and rejects line tables the JDK writer can truncate.
 *
 * <p>The class-file writer permits an entry at {@code start_pc == code_length}, although the JVM rejects it. It also
 * truncates the unsigned table-entry count, so 65,536 entries in a maximal 65,535-byte method parse back as an empty
 * table. The latter check intentionally also rejects a hand-written empty table on such a method.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LineTables {

    /**
     * Maximum method code length and line-number table entry count.
     */
    private static final int U2_MAX = 65_535;

    /**
     * Prevents construction of the read-back utility.
     */
    private LineTables() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the exact non-empty source-file value written in the class.
     *
     * @param model the parsed complete class
     * @return the written source name, or {@code null} when absent or empty
     * @throws NullPointerException if {@code model} is {@code null}
     */
    @Nullable
    public static String writtenSourceFile(@NotNull final ClassModel model) {
        Objects.requireNonNull(model, "model");
        final SourceFileAttribute attribute = model.findAttribute(Attributes.sourceFile()).orElse(null);
        if (attribute == null) {
            return null;
        }
        final String value = attribute.sourceFile().stringValue();
        return value.isEmpty() ? null : value;
    }

    /**
     * Finds the first unloadable or detectably truncated line-number table in class-file order.
     *
     * @param model the parsed complete class
     * @return the first problem, or {@code null}
     * @throws NullPointerException if {@code model} is {@code null}
     */
    @Nullable
    public static Problem problem(@NotNull final ClassModel model) {
        Objects.requireNonNull(model, "model");
        for (final MethodModel method : model.methods()) {
            final CodeAttribute code = codeAttribute(method);
            if (code == null) {
                continue;
            }
            for (final java.lang.classfile.Attribute<?> attribute : code.attributes()) {
                if (!(attribute instanceof final LineNumberTableAttribute table)) {
                    continue;
                }
                for (final LineNumberInfo line : table.lineNumbers()) {
                    if (line.startPc() >= code.codeLength()) {
                        final String display = methodDisplay(method);
                        return new Problem(
                                display,
                                "line number " + line.lineNumber() + " of method " + display
                                        + " is recorded after the method's last instruction",
                                line.lineNumber());
                    }
                }
                if (code.codeLength() == U2_MAX && table.lineNumbers().isEmpty()) {
                    final String display = methodDisplay(method);
                    return new Problem(
                            display,
                            "the line number table of method " + display + " has more than 65535 entries",
                            -1);
                }
            }
        }
        return null;
    }

    /**
     * Maps the earliest written line-number entry of one method to its retained source span.
     *
     * @param method the parsed method
     * @param map the emitted class's reverse line map
     * @return the earliest entry's mapped span, or {@code null} when metadata or a reverse mapping is absent
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static Span firstSpan(@NotNull final MethodModel method, @NotNull final JvmLineMap map) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(map, "map");
        final CodeAttribute code = codeAttribute(method);
        if (code == null) {
            return null;
        }
        LineNumberInfo first = null;
        for (final java.lang.classfile.Attribute<?> attribute : code.attributes()) {
            if (attribute instanceof final LineNumberTableAttribute table) {
                for (final LineNumberInfo line : table.lineNumbers()) {
                    if (first == null || line.startPc() < first.startPc()) {
                        first = line;
                    }
                }
            }
        }
        return first == null ? null : map.spanOf(first.lineNumber());
    }

    /**
     * Returns a method's stable diagnostic spelling.
     *
     * @param method the parsed method
     * @return method name followed by its display descriptor
     * @throws NullPointerException if {@code method} is {@code null}
     */
    @NotNull
    public static String methodDisplay(@NotNull final MethodModel method) {
        Objects.requireNonNull(method, "method");
        return method.methodName().stringValue() + method.methodTypeSymbol().displayDescriptor();
    }

    /**
     * Returns a parsed method's code attribute when present.
     *
     * @param method the parsed method
     * @return the code attribute, or {@code null} for an abstract or native method
     */
    @Nullable
    private static CodeAttribute codeAttribute(@NotNull final MethodModel method) {
        return method.findAttribute(Attributes.code()).orElse(null);
    }

    /**
     * Describes one rejected line-number table and the line usable for source attribution.
     *
     * @param method stable method display spelling
     * @param message complete deterministic rejection message
     * @param line rejected JVM line number, or {@code -1} when no individual entry survived read-back
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Problem(@NotNull String method, @NotNull String message, int line) {

        /**
         * Rejects null diagnostic text while retaining the sentinel line unchanged.
         *
         * @throws NullPointerException if {@code method} or {@code message} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Problem {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(message, "message");
        }
    }
}
