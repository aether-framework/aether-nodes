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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Groups the immutable syntax values produced by the tiny parser.
 *
 * <p>Binary and call equality is structural and therefore recursive to the expression depth. Compilation never invokes
 * expression equality or hashing; their bounded string forms are safe for diagnostics and debugging of deep input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TinySyntax {

    /**
     * Prevents construction of the syntax namespace.
     */
    private TinySyntax() {
    }

    /**
     * Separates local values from functions during name resolution.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Ns implements Namespace {

        /**
         * Namespace containing parameters, local bindings and value uses.
         */
        VALUE,

        /**
         * Namespace containing top-level functions and calls.
         */
        FUNCTION
    }

    /**
     * Represents an expression with its complete guest-source span.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Expr permits Num, Var, Binary, Call {

        /**
         * Returns the complete source span of the expression.
         *
         * @return the expression span
         */
        @NotNull
        Span span();
    }

    /**
     * Represents one signed 64-bit integer literal.
     *
     * @param value decoded literal value
     * @param span complete literal span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Num(long value, @NotNull Span span) implements Expr {

        /**
         * Rejects a missing source span.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Num {
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Represents one unresolved local-value reference.
     *
     * @param name referenced value name
     * @param span complete reference span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Var(@NotNull Name name, @NotNull Span span) implements Expr {

        /**
         * Rejects missing reference components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Var {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Represents one left-associative binary operation.
     *
     * <p>Generated equality and hashing recursively follow both operands. The compiler uses identity and iterative
     * walks instead, while {@link #toString()} stays bounded regardless of input depth.
     *
     * @param operator registered addition, subtraction or multiplication kind
     * @param left left operand
     * @param right right operand
     * @param span complete expression span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Binary(@NotNull SyntaxKind operator, @NotNull Expr left, @NotNull Expr right, @NotNull Span span)
            implements Expr {

        /**
         * Rejects missing operator, operand or span values.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Binary {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns a bounded description without traversing operands.
         *
         * @return operator display and complete expression span
         */
        @NotNull
        @Override
        public String toString() {
            return "Binary[" + this.operator.display() + " " + this.span + "]";
        }
    }

    /**
     * Represents one unresolved function call.
     *
     * <p>Generated equality and hashing recursively follow every argument. The compiler uses iterative walks instead,
     * while {@link #toString()} stays bounded regardless of input depth.
     *
     * @param callee referenced function name
     * @param arguments immutable arguments in evaluation order
     * @param span complete call span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Call(@NotNull Name callee, @NotNull @Unmodifiable List<Expr> arguments, @NotNull Span span)
            implements Expr {

        /**
         * Defensively copies arguments and rejects missing components or elements.
         *
         * @throws NullPointerException if a component or argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Call {
            Objects.requireNonNull(callee, "callee");
            arguments = List.copyOf(arguments);
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns a bounded description without traversing arguments.
         *
         * @return callee, argument count and complete call span
         */
        @NotNull
        @Override
        public String toString() {
            return "Call[" + this.callee + " /" + this.arguments.size() + " " + this.span + "]";
        }
    }

    /**
     * Represents one declared function parameter and its exact name span.
     *
     * @param name parameter name
     * @param span name span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Param(@NotNull Name name, @NotNull Span span) {

        /**
         * Rejects missing parameter components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Param {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Represents one local binding in source order.
     *
     * @param name bound value name
     * @param nameSpan exact name span
     * @param value initializer evaluated before the binding becomes visible
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Let(@NotNull Name name, @NotNull Span nameSpan, @NotNull Expr value) {

        /**
         * Rejects missing binding components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Let {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Represents one parsed top-level function declaration.
     *
     * @param name declared function name
     * @param nameSpan exact declaration-name span
     * @param parameters immutable parameters in source order
     * @param lets immutable local bindings in source order
     * @param result returned expression, or {@code null} after body recovery
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FunctionDecl(@NotNull Name name, @NotNull Span nameSpan,
                        @NotNull @Unmodifiable List<Param> parameters,
                        @NotNull @Unmodifiable List<Let> lets, @Nullable Expr result) implements Symbol {

        /**
         * Defensively copies declaration lists and rejects missing mandatory components or elements.
         *
         * @throws NullPointerException if a mandatory component or list element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        FunctionDecl {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(nameSpan, "nameSpan");
            parameters = List.copyOf(parameters);
            lets = List.copyOf(lets);
        }

        /**
         * Returns the namespace shared by all function declarations.
         *
         * @return the function namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return Ns.FUNCTION;
        }
    }
}
