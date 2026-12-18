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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries a compiled signature value together with ordered diagnostics and their source map.
 *
 * <p>A value is present exactly when the diagnostic batch has no error or bug. Warnings do not remove a value unless
 * the compiler promoted them to errors. {@link #valueOrThrow()} converts only diagnostic failure into
 * {@link InvalidSignatureException}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureResultFailure :
 * final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults().method("void send(Strng value)");
 * if (result.hasErrors()) {
 *     final String code = result.diagnostics().codeIds().getFirst();
 *     // code -> AN1075
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe when the generic value is immutable. Every value produced by the
 * signature compiler satisfies that condition.
 *
 * @param <T> immutable compiled value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler
 * @see InvalidSignatureException
 */
public final class SignatureResult<T> {

    /**
     * Compiled value or failure sentinel.
     */
    @Nullable
    private final T value;

    /**
     * Immutable diagnostic batch.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Matching source map or absence sentinel.
     */
    @Nullable
    private final SourceMap sourceMap;

    /**
     * Stores one validated result state.
     *
     * @param value compiled value or {@code null}
     * @param diagnostics immutable diagnostics
     * @param sourceMap matching source map or {@code null}
     */
    private SignatureResult(@Nullable final T value,
            @NotNull final DiagnosticList diagnostics,
            @Nullable final SourceMap sourceMap) {
        this.value = value;
        this.diagnostics = diagnostics;
        this.sourceMap = sourceMap;
    }

    /**
     * Creates a result whose value presence agrees with its diagnostic error state.
     *
     * @param <T> immutable value type
     * @param value compiled value, or {@code null} exactly when diagnostics contain an error or bug
     * @param diagnostics immutable diagnostics
     * @param sourceMap matching source map, or {@code null}
     * @return a new immutable result
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @throws IllegalArgumentException if value presence does not equal the inverse of
     *         {@code diagnostics.hasErrors()}
     */
    @Contract("_, _, _ -> new")
    @NotNull
    public static <T> SignatureResult<T> of(@Nullable final T value,
            @NotNull final DiagnosticList diagnostics,
            @Nullable final SourceMap sourceMap) {
        final DiagnosticList checked = Objects.requireNonNull(diagnostics, "diagnostics");
        if ((value == null) != checked.hasErrors()) {
            throw new IllegalArgumentException("value must be null exactly when diagnostics contain errors");
        }
        return new SignatureResult<>(value, checked, sourceMap);
    }

    /**
     * Returns the compiled value when compilation had no errors.
     *
     * @return the immutable value, or {@code null} after diagnostic failure
     */
    @Nullable
    public T value() {
        return this.value;
    }

    /**
     * Returns diagnostics sorted stably by source location.
     *
     * @return the immutable diagnostic batch
     */
    @NotNull
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Reports whether diagnostics contain an error or bug.
     *
     * @return {@code diagnostics().hasErrors()}
     */
    public boolean hasErrors() {
        return this.diagnostics.hasErrors();
    }

    /**
     * Reports whether diagnostics contain at least one warning.
     *
     * @return {@code true} when warning count is non-zero
     */
    public boolean hasWarnings() {
        return this.diagnostics.count(Severity.WARNING) > 0;
    }

    /**
     * Returns the source map needed to render diagnostics.
     *
     * @return the input map, a private text-input map when diagnostics exist, or {@code null} for a clean text input
     */
    @Nullable
    public SourceMap sourceMap() {
        return this.sourceMap;
    }

    /**
     * Returns the compiled value or throws a diagnostic boundary exception.
     *
     * @return the non-null compiled value
     * @throws InvalidSignatureException if diagnostics contain an error or bug
     */
    @NotNull
    public T valueOrThrow() {
        if (this.value == null) {
            throw new InvalidSignatureException(this.diagnostics, this.sourceMap);
        }
        return this.value;
    }

    /**
     * Returns a bounded state and severity-count summary.
     *
     * @return text such as {@code SignatureResult[ok, errors=0, warnings=1]}
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "SignatureResult[" + (this.value == null ? "failed" : "ok")
                + ", errors=" + this.diagnostics.errors().size()
                + ", warnings=" + this.diagnostics.count(Severity.WARNING) + "]";
    }
}
