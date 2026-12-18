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

package de.splatgames.aether.nodes.emit.literal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.emit.EmitCodes;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Creates diagnostics for values that a textual backend or class-file constant cannot represent.
 *
 * <h2>Usage</h2>
 * Byte-oriented emitters reject malformed UTF-16 with an {@link IllegalArgumentException}. A backend catches that
 * contract failure at the guest-value boundary and turns it into {@code AN0700} at the guest span:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=literalDiagnostic :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("main.pk", "print x"));
 * final Span span = unit.span(6, 7);
 * try {
 *     return LlvmIrLiterals.cString("\uD800", true);
 * } catch (final IllegalArgumentException exception) {
 *     final Diagnostic diagnostic = LiteralDiagnostics.unrepresentable(
 *             LiteralTarget.LLVM_IR, "a lone surrogate", span);
 *     return diagnostic.code().id() + " " + diagnostic.message().toPlainString();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>A Java source constant must satisfy both {@link JavaLiterals#MAX_CONSTANT_LENGTH} and
 * {@link JavaLiterals#MAX_CONSTANT_BYTES}. When {@link JavaLiterals#fitsConstant(String)} is false but the modified
 * UTF-8 length is no greater than 65,535, javac is rejecting the 65,535-UTF-16-unit source edge rather than the
 * class-file byte limit; callers report {@code AN0700}. Byte lengths above the class-file limit use {@code AN0701}.
 *
 * <p>The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JavaLiterals#modifiedUtf8Length(String)
 */
public final class LiteralDiagnostics {

    /**
     * Maximum modified UTF-8 payload of a class-file {@code CONSTANT_Utf8_info}.
     */
    public static final int MAX_CONSTANT_BYTES = 65_535;

    /**
     * Prevents construction of the diagnostic utility.
     */
    private LiteralDiagnostics() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates {@code AN0700} for a guest value without a spelling in the selected textual target.
     *
     * <p>The diagnostic has error severity and one primary label at {@code span}. The detail is inserted after
     * {@code cannot represent}; it is therefore a non-blank lower-case English noun phrase such as
     * {@code a lone surrogate U+D800}.
     *
     * @param target the textual target that cannot spell the value
     * @param detail the non-blank lower-case English description of the unrepresentable value
     * @param span the guest span that supplied the value
     * @return an immutable {@code AN0700} diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code detail} is blank
     */
    @NotNull
    @Contract(pure = true)
    public static Diagnostic unrepresentable(@NotNull final LiteralTarget target, @NotNull final String detail,
                                             @NotNull final Span span) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(span, "span");
        if (detail.isBlank()) {
            throw new IllegalArgumentException("detail must not be blank");
        }
        return Diagnostic.builder(
                        EmitCodes.UNREPRESENTABLE_LITERAL,
                        EmitCodes.UNREPRESENTABLE_LITERAL.template().bind(
                                Arg.text("target", target.displayName()), Arg.text("detail", detail)))
                .label(Label.primary(span))
                .build();
    }

    /**
     * Creates {@code AN0701} for text that exceeds a class-file modified-UTF-8 payload.
     *
     * <p>The diagnostic has error severity and one primary label at {@code span}. A value at or below 65,535 bytes
     * satisfies the class-file limit and is rejected as API misuse.
     *
     * @param modifiedUtf8Bytes the measured modified UTF-8 byte count, at least 65,536
     * @param span the guest span that supplied the string
     * @return an immutable {@code AN0701} diagnostic
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if {@code modifiedUtf8Bytes} is at most 65,535
     */
    @NotNull
    @Contract(pure = true)
    public static Diagnostic constantTooLarge(
            @Range(from = 65_536, to = Integer.MAX_VALUE) final int modifiedUtf8Bytes,
            @NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        if (modifiedUtf8Bytes <= MAX_CONSTANT_BYTES) {
            throw new IllegalArgumentException(
                    "modifiedUtf8Bytes must exceed " + MAX_CONSTANT_BYTES + ": " + modifiedUtf8Bytes);
        }
        return Diagnostic.builder(
                        EmitCodes.STRING_CONSTANT_TOO_LARGE,
                        EmitCodes.STRING_CONSTANT_TOO_LARGE.template().bind(
                                Arg.number("bytes", modifiedUtf8Bytes)))
                .label(Label.primary(span))
                .build();
    }
}
