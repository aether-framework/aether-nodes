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

package de.splatgames.aether.nodes.examples.signatures;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Represents the value produced by either Java-like signature example grammar.
 *
 * <p>The name may be empty after hand-written parser recovery. Parameters retain source order, and the constructor
 * takes an immutable snapshot of the list. Values are immutable and thread-safe.
 *
 * @param returnType source-spelled return type
 * @param name method name; an empty string represents a recovered missing identifier
 * @param parameters method parameters in source order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SigParser
 * @see SigGrammar
 */
public record MethodSig(@NotNull TypeRef returnType, @NotNull String name, @NotNull List<Param> parameters) {

    /**
     * Rejects null components and takes an immutable snapshot of the parameter list.
     *
     * @throws NullPointerException if any component or parameter is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MethodSig {
        Objects.requireNonNull(returnType, "returnType");
        Objects.requireNonNull(name, "name");
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
    }

    /**
     * Returns the source-like spelling used by the example corpus.
     *
     * @return the return type, method name and comma-separated parameters
     */
    @Override
    @NotNull
    public String toString() {
        final StringBuilder result = new StringBuilder();
        result.append(this.returnType.javaLike()).append(' ').append(this.name).append('(');
        for (int index = 0; index < this.parameters.size(); index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(this.parameters.get(index));
        }
        return result.append(')').toString();
    }
}
