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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.include.IncludeFailure;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents the result of resolving one textual include request.
 *
 * <p>The permitted set is closed forever, so exhaustive switches are safe. A successful {@link Enter} identifies the
 * exact unit that a handler may return in {@link DirectiveOutcome.Enter}; {@link Skipped} records a non-error reason
 * for producing no unit; {@link Failed} records an error already reported by the include service.
 *
 * <h2>Thread safety</h2>
 * Every variant is immutable and thread-safe. A referenced source unit retains the source model's thread-safety.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IncludeService
 */
public sealed interface TextualInclude permits TextualInclude.Enter, TextualInclude.Skipped, TextualInclude.Failed {

    /**
     * Identifies a resolved source unit ready to enter.
     *
     * <p>Equality compares source-unit identity, hashing uses its lineage-local index, and the bounded string form
     * includes only its source id.
     *
     * @param unit the included source unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Enter(@NotNull SourceUnit unit) implements TextualInclude {

        /**
         * Rejects a missing source unit.
         *
         * @throws NullPointerException if {@code unit} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Enter {
            Objects.requireNonNull(unit, "unit");
        }

        /**
         * Compares source-unit identity.
         *
         * @param other the candidate result
         * @return {@code true} when both results hold the same unit instance
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof Enter enter && this.unit == enter.unit;
        }

        /**
         * Hashes the source unit's stable lineage-local index.
         *
         * @return {@link SourceUnit#index()}
         */
        @Override
        public int hashCode() {
            return this.unit.index();
        }

        /**
         * Returns a bounded summary containing only the source id.
         *
         * @return the entered unit id
         */
        @NotNull
        @Override
        public String toString() {
            return "Enter[" + this.unit.id() + ']';
        }
    }

    /**
     * Indicates that policy or a cache suppressed entry without an error.
     *
     * <p>Only {@link IncludeEdgeKind#SKIPPED_GUARDED}, {@link IncludeEdgeKind#SKIPPED_ONCE}, and
     * {@link IncludeEdgeKind#CACHED} are valid reasons. Hashing uses the enum ordinal rather than identity hashing.
     *
     * @param reason the non-error include-edge result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Skipped(@NotNull IncludeEdgeKind reason) implements TextualInclude {

        /**
         * Validates that the edge kind represents a non-error skipped request.
         *
         * @throws NullPointerException if {@code reason} is {@code null}
         * @throws IllegalArgumentException if {@code reason} is not a supported skipped or cached result
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Skipped {
            Objects.requireNonNull(reason, "reason");
            if (reason != IncludeEdgeKind.SKIPPED_GUARDED
                    && reason != IncludeEdgeKind.SKIPPED_ONCE
                    && reason != IncludeEdgeKind.CACHED) {
                throw new IllegalArgumentException("reason is not a skipped textual include: " + reason);
            }
        }

        /**
         * Compares the skipped reason by enum identity.
         *
         * @param other the candidate result
         * @return {@code true} when both results hold the same reason
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof Skipped skipped && this.reason == skipped.reason;
        }

        /**
         * Hashes the stable declaration position of the reason.
         *
         * @return {@link Enum#ordinal()} for {@link #reason()}
         */
        @Override
        public int hashCode() {
            return this.reason.ordinal();
        }
    }

    /**
     * Indicates that the include service reported an error.
     *
     * <p>The proof prevents a caller from manufacturing a failed result without first reporting its cause. Hashing uses
     * the stable failure ordinal and the deterministic proof hash.
     *
     * @param failure the category of include failure
     * @param proof proof minted by the reported include error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Failed(@NotNull IncludeFailure failure, @NotNull ErrorReported proof) implements TextualInclude {

        /**
         * Rejects a missing failure category or proof.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(proof, "proof");
        }

        /**
         * Compares the failure category and diagnostic proof.
         *
         * @param other the candidate result
         * @return {@code true} when both components compare equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof Failed failed
                    && this.failure == failed.failure
                    && this.proof.equals(failed.proof);
        }

        /**
         * Hashes stable failure and proof values without enum identity hashing.
         *
         * @return {@code 31 * failure.ordinal() + proof.hashCode()}
         */
        @Override
        public int hashCode() {
            return 31 * this.failure.ordinal() + this.proof.hashCode();
        }
    }
}
