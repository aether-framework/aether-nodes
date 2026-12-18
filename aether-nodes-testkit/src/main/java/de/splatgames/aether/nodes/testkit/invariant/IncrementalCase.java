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

package de.splatgames.aether.nodes.testkit.invariant;

import de.splatgames.aether.nodes.testkit.generate.EditGenerator;
import de.splatgames.aether.nodes.testkit.generate.GeneratedEdit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries original text, one valid edit and the seed that reproduces it.
 *
 * <p>Cases emitted by {@link EditGenerator#cases(String, int)} can be reproduced by constructing a generator with
 * {@link #seed()} and calling {@link EditGenerator#next(String)} once with {@link #before()} and the same line-break
 * configuration. {@link InvariantViolation#NO_SEED} denotes a manually constructed unseeded case. The value is
 * immutable and thread-safe.
 *
 * @param before complete text before the edit
 * @param edit edit whose end does not exceed the text length
 * @param seed generator seed, or {@link InvariantViolation#NO_SEED}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Invariants#incrementalEqualsFull(java.util.function.Function, java.util.function.BiFunction,
 *         java.util.function.Function)
 */
public record IncrementalCase(@NotNull String before, @NotNull GeneratedEdit edit, long seed) {

    /**
     * Validates the text and edit range.
     *
     * @throws NullPointerException if {@code before} or {@code edit} is {@code null}
     * @throws IllegalArgumentException if the edit end exceeds the original text length
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncrementalCase {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(edit, "edit");
        if (edit.end() > before.length()) {
            throw new IllegalArgumentException(
                    "edit end " + edit.end() + " exceeds text length " + before.length());
        }
    }

    /**
     * Applies the edit to the original text on every call.
     *
     * <p>The result is not cached. Cost is linear in the original and replacement lengths.
     *
     * @return the complete text after the edit
     */
    @NotNull
    @Contract(pure = true)
    public String after() {
        return this.edit.applyTo(this.before);
    }

    /**
     * Renders bounded metadata without including the original text.
     *
     * @return the original length, bounded edit rendering and decimal seed
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "IncrementalCase[before=" + this.before.length() + " chars, edit=" + this.edit
                + ", seed=" + this.seed + ']';
    }
}
