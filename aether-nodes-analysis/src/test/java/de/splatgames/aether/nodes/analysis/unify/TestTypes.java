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

package de.splatgames.aether.nodes.analysis.unify;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Supplies the compact type model shared by unification tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestTypes {

    /**
     * Integer leaf.
     */
    @NotNull
    static final Term INT = Term.leaf("Int");

    /**
     * Boolean leaf.
     */
    @NotNull
    static final Term BOOL = Term.leaf("Bool");

    /**
     * Poison leaf.
     */
    @NotNull
    static final Term ERR = Term.leaf("Error");

    /**
     * Prevents fixture instantiation.
     */
    private TestTypes() {
    }

    /**
     * Rethrows a checked failure through a callback signature that cannot declare it.
     *
     * @param exception the non-null failure to rethrow
     * @param <E> the inferred unchecked exception type
     * @throws E always
     */
    @SuppressWarnings("unchecked")
    static <E extends Throwable> void throwUnchecked(@NotNull final Throwable exception) throws E {
        throw (E) exception;
    }

    /**
     * Creates a variable term.
     *
     * @param variable the inference-variable handle
     * @return its fixture representation
     */
    @NotNull
    static Term var(@NotNull final InferenceVar variable) {
        return Term.variable(variable);
    }

    /**
     * Creates a unary list term.
     *
     * @param child the element type
     * @return {@code List<child>}
     */
    @NotNull
    static Term list(@NotNull final Term child) {
        return Term.node("List", child);
    }

    /**
     * Creates a binary pair term.
     *
     * @param first the first component
     * @param second the second component
     * @return {@code Pair<first, second>}
     */
    @NotNull
    static Term pair(@NotNull final Term first, @NotNull final Term second) {
        return Term.node("Pair", first, second);
    }

    /**
     * Renders small fixture terms in source order.
     *
     * @param term the term to render
     * @return its compact spelling
     */
    @NotNull
    static String print(@NotNull final Term term) {
        if (term.variable() != null) {
            return term.variable().toString();
        }
        if (term.args().isEmpty()) {
            return term.head();
        }
        final ArrayList<String> children = new ArrayList<>(term.args().size());
        for (final Term child : term.args()) {
            children.add(print(child));
        }
        return term.head() + "<" + String.join(", ", children) + ">";
    }

    /**
     * Represents one variable, leaf or constructor in the fixture model.
     *
     * @param variable the represented variable, or {@code null} for a structural term
     * @param head the constructor or leaf name
     * @param args the ordered immutable children
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Term(@Nullable InferenceVar variable, @NotNull String head,
                @NotNull @Unmodifiable List<Term> args) {

        /**
         * Copies and validates fixture components.
         *
         * @throws NullPointerException if {@code head}, {@code args} or a child is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Term {
            Objects.requireNonNull(head, "head");
            args = List.copyOf(args);
        }

        /**
         * Creates a variable term.
         *
         * @param variable the represented handle
         * @return a new variable term
         */
        @NotNull
        static Term variable(@NotNull final InferenceVar variable) {
            return new Term(Objects.requireNonNull(variable, "variable"), "", List.of());
        }

        /**
         * Creates a structural leaf.
         *
         * @param head the leaf name
         * @return a new leaf
         */
        @NotNull
        static Term leaf(@NotNull final String head) {
            return new Term(null, head, List.of());
        }

        /**
         * Creates a structural constructor.
         *
         * @param head the constructor name
         * @param args the ordered children
         * @return a new node
         */
        @NotNull
        static Term node(@NotNull final String head, @NotNull final Term... args) {
            return new Term(null, head, List.of(args));
        }
    }

    /**
     * Exposes fixture terms to the production unifier and records rebuilds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static class TermStructure implements TypeStructure<Term> {

        /**
         * Number of calls that rebuilt children.
         */
        private int withChildrenCalls;

        /**
         * Number of child reads.
         */
        private int childCalls;

        /**
         * Whether children are returned as fresh equal fixture instances.
         */
        private boolean freshChildren;

        /**
         * Whether each variable representation is interned by handle.
         */
        private boolean internVariables;

        /**
         * Interned variable representations when interning is enabled.
         */
        @NotNull
        private final Map<InferenceVar, Term> variableTerms = new HashMap<>();

        /**
         * Whether equal constructor heads deliberately claim mismatched arity.
         */
        private boolean violateArity;

        /**
         * Optional callback failure propagated by the unifier.
         */
        @Nullable
        private RuntimeException failure;

        /**
         * Creates a normally behaving fixture structure.
         */
        TermStructure() {
        }

        /**
         * Enables an inconsistent same-shape response.
         *
         * @return this mutable fixture
         */
        @NotNull
        TermStructure violatingArity() {
            this.violateArity = true;
            return this;
        }

        /**
         * Returns fresh equal instances from child reads.
         *
         * @return this mutable fixture
         */
        @NotNull
        TermStructure withFreshChildren() {
            this.freshChildren = true;
            return this;
        }

        /**
         * Interns every variable representation by its inference-variable handle.
         *
         * @return this mutable fixture
         */
        @NotNull
        TermStructure interningVariables() {
            this.internVariables = true;
            return this;
        }

        /**
         * Configures a failure from the next shape comparison.
         *
         * @param exception the exact exception to propagate
         * @return this mutable fixture
         */
        @NotNull
        TermStructure failingWith(@NotNull final RuntimeException exception) {
            this.failure = Objects.requireNonNull(exception, "exception");
            return this;
        }

        /**
         * Returns the rebuild call count.
         *
         * @return the number of calls to {@link #withChildren(Term, List)}
         */
        int withChildrenCalls() {
            return this.withChildrenCalls;
        }

        /**
         * Returns the child-read call count.
         *
         * @return the number of calls to {@link #child(Term, int)}
         */
        int childCalls() {
            return this.childCalls;
        }

        /**
         * Recognises fixture variable terms.
         *
         * @param type the term to inspect
         * @return its variable, or {@code null}
         */
        @Nullable
        @Override
        public InferenceVar asVariable(@NotNull final Term type) {
            return Objects.requireNonNull(type, "type").variable();
        }

        /**
         * Creates or looks up a fixture variable term.
         *
         * @param variable the represented handle
         * @return a variable term, interned when configured
         */
        @NotNull
        @Override
        public Term fromVariable(@NotNull final InferenceVar variable) {
            Objects.requireNonNull(variable, "variable");
            if (this.internVariables) {
                return this.variableTerms.computeIfAbsent(variable, Term::variable);
            }
            return Term.variable(variable);
        }

        /**
         * Compares fixture constructor names and, normally, arities.
         *
         * @param a the first term
         * @param b the second term
         * @return whether the terms claim the same shape
         */
        @Override
        public boolean sameShape(@NotNull final Term a, @NotNull final Term b) {
            final RuntimeException configured = this.failure;
            if (configured != null) {
                throw configured;
            }
            if (this.violateArity) {
                return a.head().equals(b.head());
            }
            return a.head().equals(b.head()) && a.args().size() == b.args().size();
        }

        /**
         * Returns the fixture child count.
         *
         * @param type the term to inspect
         * @return its argument-list size
         */
        @Override
        public int arity(@NotNull final Term type) {
            return type.args().size();
        }

        /**
         * Reads one fixture child, optionally as a fresh equal instance.
         *
         * @param type the parent term
         * @param index the child index
         * @return the indexed child or a fresh equal copy
         */
        @NotNull
        @Override
        public Term child(@NotNull final Term type, final int index) {
            this.childCalls++;
            final Term child = type.args().get(index);
            if (!this.freshChildren) {
                return child;
            }
            return new Term(child.variable(), child.head(), child.args());
        }

        /**
         * Rebuilds a fixture constructor and records the call.
         *
         * @param type the original constructor
         * @param children the replacement children
         * @return the rebuilt constructor
         */
        @NotNull
        @Override
        public Term withChildren(@NotNull final Term type, @NotNull @Unmodifiable final List<Term> children) {
            this.withChildrenCalls++;
            return new Term(null, type.head(), children);
        }

        /**
         * Recognises the shared poison fixture.
         *
         * @param type the term to inspect
         * @return {@code true} only for {@link TestTypes#ERR}
         */
        @Override
        public boolean isError(@NotNull final Term type) {
            return type == ERR;
        }
    }
}
