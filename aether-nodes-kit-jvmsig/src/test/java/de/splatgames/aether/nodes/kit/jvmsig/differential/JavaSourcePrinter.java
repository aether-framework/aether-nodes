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

package de.splatgames.aether.nodes.kit.jvmsig.differential;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Renders generated differential cases into one compilable Java source unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JavaSourcePrinter {

    /**
     * Prevents instantiation of the stateless source printer.
     */
    private JavaSourcePrinter() {
    }

    /**
     * Prints host members, generated top-level declarations, and shared fixture classes in deterministic order.
     *
     * @param cases the generated cases in index order
     * @return a complete {@code gen.Host} compilation unit
     * @throws NullPointerException if {@code cases} or an element is {@code null}
     */
    @Contract(pure = true)
    @NotNull
    static String print(@NotNull final List<CaseGenerator.Case> cases) {
        Objects.requireNonNull(cases, "cases");
        final StringBuilder source = new StringBuilder("""
                package gen;

                public abstract class Host<H0, H1 extends Number, H2 extends Exception> {
                """);
        for (int index = 0; index < cases.size(); index++) {
            final CaseGenerator.Case generated = Objects.requireNonNull(cases.get(index), "cases[" + index + "]");
            if (generated.hostMember()) {
                source.append("    ").append(generated.source()).append('\n');
            }
        }
        source.append("}\n\n");
        source.append("abstract class GBase<A> {}\n");
        source.append("class Outer<A> { class In<B> {} static class Nest<C> {} }\n");
        for (final CaseGenerator.Case generated : cases) {
            if (!generated.hostMember()) {
                source.append(generated.source()).append('\n');
            }
        }
        return source.toString();
    }
}
