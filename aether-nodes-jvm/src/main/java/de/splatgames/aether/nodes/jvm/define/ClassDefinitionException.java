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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.jvm.JvmCodes;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.lang.constant.ClassDesc;
import java.util.Objects;

/**
 * Reports a VM rejection while an emitted class is defined or linked for method lookup.
 *
 * <p>The exception carries the locationless {@code AN0729} diagnostic and retains the original VM failure as its cause.
 * Verification details are preserved as bounded notes, while run-specific hidden-class addresses are removed. The
 * exception is an API-operation failure rather than a fail-fast conversion of a result and therefore extends
 * {@link RuntimeException} directly.
 *
 * <p>Instances keep ordinary stack traces. Retained state is immutable and safe to read from multiple threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassDefiner
 */
public final class ClassDefinitionException extends RuntimeException {

    /**
     * Serialization id for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Nominal emitted class rejected by the VM.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final ClassDesc className;

    /**
     * Structured definition failure computed once at construction.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final Diagnostic diagnostic;

    /**
     * Creates one package-owned definition failure.
     *
     * @param className the nominal name of the emitted class being defined or linked
     * @param cause the original VM or loading failure
     * @throws NullPointerException if {@code className} or {@code cause} is {@code null}
     */
    ClassDefinitionException(@NotNull final ClassDesc className, @NotNull final Throwable cause) {
        this(className, cause, createDiagnostic(className, cause));
    }

    /**
     * Stores an already computed diagnostic while initializing the exception message.
     *
     * @param className the nominal emitted class name
     * @param cause the original failure
     * @param diagnostic the immutable structured failure
     */
    private ClassDefinitionException(@NotNull final ClassDesc className, @NotNull final Throwable cause,
                                     @NotNull final Diagnostic diagnostic) {
        super(diagnostic.message().toPlainString(), cause);
        this.className = className;
        this.diagnostic = diagnostic;
    }

    /**
     * Returns the stable nominal class name without a hidden-class VM suffix.
     *
     * @return the descriptor supplied by the emitted class
     */
    @NotNull
    @Contract(pure = true)
    public ClassDesc className() {
        return this.className;
    }

    /**
     * Returns the structured {@code AN0729} definition diagnostic.
     *
     * @return the same immutable diagnostic on every call
     */
    @NotNull
    @Contract(pure = true)
    public Diagnostic toDiagnostic() {
        return this.diagnostic;
    }

    /**
     * Builds the bounded deterministic definition diagnostic.
     *
     * @param className the nominal emitted class name
     * @param cause the original VM failure
     * @return the immutable diagnostic
     * @throws NullPointerException if {@code className} or {@code cause} is {@code null}
     */
    @NotNull
    private static Diagnostic createDiagnostic(@NotNull final ClassDesc className,
                                               @NotNull final Throwable cause) {
        Objects.requireNonNull(className, "className");
        Objects.requireNonNull(cause, "cause");
        final String causeText = ClassFileFailures.message(cause);
        final String headline = ClassFileFailures.withoutHiddenClassAddresses(
                ClassFileFailures.firstLine(causeText, 512)).strip();
        Diagnostic.Builder builder = Diagnostic.builder(
                        JvmCodes.DEFINITION_FAILED,
                        JvmCodes.DEFINITION_FAILED.template().bind(
                                Arg.code("class", ClassFileFailures.binaryName(className)),
                                Arg.text("message", headline)))
                .note("the JVM reported " + ClassFileFailures.withoutHiddenClassAddresses(
                        cause.getClass().getName()));
        final String message = cause.getMessage();
        if (message != null) {
            int noteCount = 0;
            int cursor = skipLine(message, 0);
            while (cursor < message.length() && noteCount < 16) {
                final int end = lineEnd(message, cursor);
                final String detail = message.substring(cursor, end).trim();
                if (!detail.isBlank()) {
                    builder = builder.note(ClassFileFailures.firstLine(
                            ClassFileFailures.withoutHiddenClassAddresses(detail), 512));
                    noteCount++;
                }
                cursor = skipLine(message, end);
            }
        }
        if (cause instanceof VerifyError) {
            builder = builder.help(
                    "emit with VerifyPolicy.ALWAYS to report verification errors when the class is emitted");
        }
        return builder.build();
    }

    /**
     * Finds the next CR or LF without treating other Unicode separators as line endings.
     *
     * @param text the complete exception message
     * @param start the first UTF-16 unit to inspect
     * @return the line-ending offset or {@code text.length()}
     */
    private static int lineEnd(@NotNull final String text, final int start) {
        int cursor = start;
        while (cursor < text.length()) {
            final char unit = text.charAt(cursor);
            if (unit == '\r' || unit == '\n') {
                return cursor;
            }
            cursor++;
        }
        return text.length();
    }

    /**
     * Skips one CR, LF or CRLF sequence at an already found line boundary.
     *
     * @param text the complete exception message
     * @param start a line-ending offset, or an offset within the first line
     * @return the first offset of the following line, or {@code text.length()}
     */
    private static int skipLine(@NotNull final String text, final int start) {
        int cursor = lineEnd(text, start);
        if (cursor < text.length() && text.charAt(cursor) == '\r') {
            cursor++;
            if (cursor < text.length() && text.charAt(cursor) == '\n') {
                cursor++;
            }
        } else if (cursor < text.length()) {
            cursor++;
        }
        return cursor;
    }
}
