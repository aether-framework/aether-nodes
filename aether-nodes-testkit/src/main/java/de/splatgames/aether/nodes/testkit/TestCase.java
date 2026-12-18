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

package de.splatgames.aether.nodes.testkit;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.Objects;

/**
 * Describes one named executable leaf in a runner-agnostic test tree.
 *
 * <p>Equality and hashing use record semantics, including the callback's own equality. The bounded string rendering
 * omits the callback so diagnostics never expose captured state. The record is immutable; the callback implementation
 * remains responsible for the thread safety of state it captures.
 *
 * @param name non-blank display name
 * @param source optional navigable source URI
 * @param body callback run by a test adapter
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TestGroup
 */
public record TestCase(@NotNull String name, @Nullable URI source, @NotNull TestBody body) implements TestNode {

    /**
     * Validates the display name and callback.
     *
     * @throws NullPointerException if {@code name} or {@code body} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank according to {@link String#isBlank()}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TestCase {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(body, "body");
        if (name.isBlank()) {
            throw new IllegalArgumentException("test name must not be blank");
        }
    }

    /**
     * Renders identity and source without evaluating or exposing the callback.
     *
     * @return bounded case rendering
     */
    @Override
    @NotNull
    public String toString() {
        return "TestCase[name=" + this.name + ", source=" + this.source + ']';
    }
}
