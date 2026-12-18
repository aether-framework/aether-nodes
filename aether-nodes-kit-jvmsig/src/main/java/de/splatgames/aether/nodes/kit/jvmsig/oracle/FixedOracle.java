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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Implements an authoritative, fixed set of class answers.
 *
 * <p>The copied map is never mutated and only read by key, so argument iteration order cannot affect an answer.
 *
 * <h2>Thread safety</h2>
 * <p>The oracle is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOracle#of(Collection)
 */
final class FixedOracle implements ClassOracle {

    /**
     * The copied class information keyed by exact internal name.
     */
    @NotNull
    private final Map<String, ClassInfo> classes;

    /**
     * Copies and validates the fixed class collection.
     *
     * @param classes the input values
     * @throws NullPointerException if an element is {@code null}
     * @throws IllegalArgumentException if two values have the same internal name
     */
    FixedOracle(@NotNull final Collection<ClassInfo> classes) {
        final Map<String, ClassInfo> copied = new LinkedHashMap<>();
        for (final ClassInfo info : classes) {
            final ClassInfo checked = Objects.requireNonNull(info, "class information");
            if (copied.putIfAbsent(checked.internalName(), checked) != null) {
                throw new IllegalArgumentException("duplicate class information for " + checked.internalName());
            }
        }
        this.classes = Collections.unmodifiableMap(copied);
    }

    /**
     * Returns the stored value or an authoritative absent answer.
     *
     * @param internalName the internal name to validate and look up
     * @return the stored instance, or a new absent answer
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalArgumentException if {@code internalName} is malformed
     */
    @Override
    @NotNull
    public ClassInfo lookup(@NotNull final String internalName) {
        final String checkedName = JvmNames.requireInternalName(
                Objects.requireNonNull(internalName, "internalName"), "class internal name");
        final ClassInfo answer = this.classes.getOrDefault(checkedName, null);
        return answer == null ? ClassInfo.absent(checkedName) : answer;
    }

    /**
     * Returns a bounded summary of the fixed set size.
     *
     * @return text such as {@code ClassOracle.of(3 classes)}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ClassOracle.of(" + this.classes.size() + " classes)";
    }
}
