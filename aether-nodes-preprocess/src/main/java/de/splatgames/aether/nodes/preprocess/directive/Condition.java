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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents a true, false, or already-diagnosed invalid conditional result.
 *
 * <p>The permitted set is closed forever, so exhaustive switches are safe. {@link Invalid} selects no branch just like
 * {@link False}; its proof records that the evaluator already reported the cause, commonly {@code AN0426}, or
 * {@code AN0425} when expansion produced no condition.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=conditionEvaluator :
 * final ConditionEvaluator<DirectiveContext> evaluator = (context, line) -> {
 *     return switch (line.argumentText()) {
 *         case "on" -> Condition.of(true);
 *         case "off" -> Condition.of(false);
 *         default -> {
 *             final ErrorReported proof = context.diagnostics().error(
 *                     PreprocessCodes.INVALID_CONDITION,
 *                     line.argument(),
 *                     Arg.text("detail", "expected on or off, found " + line.argumentText()));
 *             yield new Condition.Invalid(proof);
 *         }
 *     };
 * };
 * return evaluator;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * All variants are immutable and thread-safe. {@link #of(boolean)} returns shared true and false values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConditionEvaluator
 */
public sealed interface Condition permits Condition.True, Condition.False, Condition.Invalid {

    /**
     * Represents a condition that selects its branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record True() implements Condition {

        /**
         * Stores the shared true result.
         */
        private static final True INSTANCE = new True();
    }

    /**
     * Represents a valid condition that does not select its branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record False() implements Condition {

        /**
         * Stores the shared false result.
         */
        private static final False INSTANCE = new False();
    }

    /**
     * Represents an invalid condition whose error has already been reported.
     *
     * <p>The result does not select its branch. Proof equality is type-based, so all valid {@link Invalid} values
     * compare equal even when their diagnostics came from different locations.
     *
     * @param proof proof minted by the reported condition error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Invalid(@NotNull ErrorReported proof) implements Condition {

        /**
         * Rejects a missing diagnostic proof.
         *
         * @throws NullPointerException if {@code proof} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Invalid {
            Objects.requireNonNull(proof, "proof");
        }
    }

    /**
     * Converts a primitive boolean to a shared conditional result.
     *
     * @param value the truth value to represent
     * @return the shared {@link True} or {@link False} instance
     */
    @NotNull
    @Contract(pure = true)
    static Condition of(final boolean value) {
        return value ? True.INSTANCE : False.INSTANCE;
    }
}
