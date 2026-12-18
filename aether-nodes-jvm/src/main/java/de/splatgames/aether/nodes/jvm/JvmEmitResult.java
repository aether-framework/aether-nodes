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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Represents either one complete JVM class emission or one diagnosed failure.
 *
 * <h2>Contract</h2>
 * <p>The permitted result set is closed permanently so callers may use an exhaustive pattern switch. An
 * {@link Emitted} result carries the class and exposes its warnings as diagnostics. A {@link Failed} result carries one
 * failure diagnostic, optional bytes written before a later check failed, and complete JDK verifier messages where
 * applicable. All arrays and collections are copied at the boundary.
 *
 * <p>{@link #emittedOrThrow()} provides the fail-fast boundary. Ordinary emission failures remain values; the method
 * converts only a {@link Failed} result into a {@link JvmEmitException} retaining that exact result.
 *
 * <h2>Thread safety</h2>
 * <p>Both permitted implementations are immutable and safe to share between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JvmEmitter#emit(java.lang.constant.ClassDesc, java.util.function.Consumer)
 */
public sealed interface JvmEmitResult permits JvmEmitResult.Emitted, JvmEmitResult.Failed {

    /**
     * Returns the emitted class or crosses the diagnostic exception boundary.
     *
     * @return the complete emitted class
     * @throws JvmEmitException if this result is {@link Failed}; the exception retains this result by identity
     */
    @NotNull
    EmittedClass emittedOrThrow();

    /**
     * Returns every diagnostic carried by the result.
     *
     * @return emitted warnings for {@link Emitted}, or a one-item list containing the failure diagnostic for
     *         {@link Failed}
     */
    @NotNull
    @Unmodifiable
    List<Diagnostic> diagnostics();

    /**
     * Tests whether a complete class was emitted.
     *
     * @return {@code true} for {@link Emitted} and {@code false} for {@link Failed}
     */
    boolean isEmitted();

    /**
     * Carries one successfully emitted class.
     *
     * @param emitted the complete class and metadata
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Emitted(@NotNull EmittedClass emitted) implements JvmEmitResult {

        /**
         * Rejects a null emitted class.
         *
         * @throws NullPointerException if {@code emitted} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Emitted {
            Objects.requireNonNull(emitted, "emitted");
        }

        /**
         * Returns the complete emitted class.
         *
         * @return the retained immutable class
         */
        @NotNull
        @Override
        public EmittedClass emittedOrThrow() {
            return this.emitted;
        }

        /**
         * Returns non-fatal diagnostics retained by the class.
         *
         * @return the emitted class's unmodifiable warning list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<Diagnostic> diagnostics() {
            return this.emitted.warnings();
        }

        /**
         * Identifies the successful branch.
         *
         * @return {@code true}
         */
        @Override
        public boolean isEmitted() {
            return true;
        }
    }

    /**
     * Carries one classified and diagnosed emission failure.
     *
     * <p>{@code partialBytes} is non-null only when the class was completely written before a later structural, frame,
     * hierarchy or verification check failed. {@code verifyErrors} preserves complete verifier messages in JDK order
     * for verifier failures and is empty for every other failure.
     *
     * @param failure the stable failure classification
     * @param diagnostic the one coded diagnostic exposed by {@link #diagnostics()}
     * @param partialBytes complete bytes written before the failure was detected, or {@code null}
     * @param verifyErrors complete verifier messages in verifier order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Failed(@NotNull JvmEmitFailure failure,
            @NotNull Diagnostic diagnostic,
            byte @Nullable [] partialBytes,
            @NotNull @Unmodifiable List<String> verifyErrors) implements JvmEmitResult {

        /**
         * Validates required state and takes defensive copies.
         *
         * @throws NullPointerException if {@code failure}, {@code diagnostic}, {@code verifyErrors} or an error message
         *         is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(diagnostic, "diagnostic");
            partialBytes = partialBytes == null ? null : partialBytes.clone();
            verifyErrors = List.copyOf(Objects.requireNonNull(verifyErrors, "verifyErrors"));
        }

        /**
         * Throws the fail-fast exception retaining this failure.
         *
         * @return never returns normally
         * @throws JvmEmitException always, with {@link JvmEmitException#failure()} equal to this result by identity
         */
        @NotNull
        @Override
        public EmittedClass emittedOrThrow() {
            throw new JvmEmitException(this);
        }

        /**
         * Returns the one failure diagnostic.
         *
         * @return an unmodifiable one-item list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<Diagnostic> diagnostics() {
            return List.of(this.diagnostic);
        }

        /**
         * Identifies the failed branch.
         *
         * @return {@code false}
         */
        @Override
        public boolean isEmitted() {
            return false;
        }

        /**
         * Returns a defensive copy of bytes written before a later check failed.
         *
         * @return a fresh copy, or {@code null} when writing itself failed
         */
        @Nullable
        @Override
        public byte[] partialBytes() {
            return this.partialBytes == null ? null : this.partialBytes.clone();
        }

        /**
         * Compares arrays by content and every other component structurally.
         *
         * @param other the candidate value
         * @return {@code true} when both failures carry equal content
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Failed that)) {
                return false;
            }
            return this.failure == that.failure
                    && this.diagnostic.equals(that.diagnostic)
                    && Arrays.equals(this.partialBytes, that.partialBytes)
                    && this.verifyErrors.equals(that.verifyErrors);
        }

        /**
         * Hashes the enum ordinal and retained content without identity-dependent enum hashes.
         *
         * @return a deterministic structural hash code
         */
        @Override
        public int hashCode() {
            int result = this.failure.ordinal();
            result = 31 * result + diagnosticHash(this.diagnostic);
            result = 31 * result + Arrays.hashCode(this.partialBytes);
            result = 31 * result + this.verifyErrors.hashCode();
            return result;
        }

        /**
         * Hashes public diagnostic structure without depending on nested enum identity hashes.
         *
         * <p>Equal diagnostics always expose equal component spellings. Unequal components may deliberately collide,
         * as any legal hash can, but every contribution remains stable between JVM processes.
         *
         * @param diagnostic the diagnostic to hash
         * @return a deterministic structural hash
         */
        private static int diagnosticHash(@NotNull final Diagnostic diagnostic) {
            int result = diagnostic.severity().ordinal();
            result = 31 * result + (diagnostic.code() == null ? 0 : diagnostic.code().id().hashCode());
            result = 31 * result + diagnostic.message().toRawString().hashCode();
            result = 31 * result + diagnostic.labels().toString().hashCode();
            result = 31 * result + diagnostic.notes().toString().hashCode();
            result = 31 * result + diagnostic.suggestions().toString().hashCode();
            result = 31 * result + diagnostic.trace().toString().hashCode();
            result = 31 * result + diagnostic.tags().toString().hashCode();
            result = 31 * result + Objects.hashCode(diagnostic.payload());
            return result;
        }

        /**
         * Returns a bounded summary without expanding bytes, diagnostics or verifier messages.
         *
         * @return the failure kind, code, optional byte count and verifier-message count
         */
        @NotNull
        @Override
        public String toString() {
            final String bytes = this.partialBytes == null ? "null" : this.partialBytes.length + " bytes";
            return "Failed[failure=" + this.failure + ", code=" + this.failure.code().id() + ", partialBytes="
                    + bytes + ", verifyErrors=" + this.verifyErrors.size() + "]";
        }
    }
}
