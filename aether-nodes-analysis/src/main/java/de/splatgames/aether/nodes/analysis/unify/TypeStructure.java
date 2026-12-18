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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes the variable and child structure of a language-defined type representation.
 *
 * <p>The unifier calls this SPI; language code supplies a pure deterministic implementation and does not invoke it as a
 * service. Callbacks must not access the associated {@link UnificationTable}. A callback exception propagates unchanged
 * after the current unification attempt has rolled back.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisTypeStructure :
 * record Ty(@Nullable InferenceVar variable, @NotNull String name, @NotNull List<Ty> args) {
 * }
 * final TypeStructure<Ty> structure = new TypeStructure<>() {
 *     @Nullable
 *     @Override
 *     public InferenceVar asVariable(@NotNull final Ty type) {
 *         return type.variable();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Ty fromVariable(@NotNull final InferenceVar variable) {
 *         return new Ty(variable, "", List.of());
 *     }
 *
 *     @Override
 *     public boolean sameShape(@NotNull final Ty a, @NotNull final Ty b) {
 *         return a.name().equals(b.name()) && a.args().size() == b.args().size();
 *     }
 *
 *     @Override
 *     public int arity(@NotNull final Ty type) {
 *         return type.args().size();
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Ty child(@NotNull final Ty type, final int index) {
 *         return type.args().get(index);
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Ty withChildren(@NotNull final Ty type,
 *                            @NotNull @Unmodifiable final List<Ty> children) {
 *         return new Ty(null, type.name(), children);
 *     }
 * };
 * final UnificationTable<Ty> table = UnificationTable.create();
 * final InferenceVar element = table.newVar(0);
 * final Ty variable = structure.fromVariable(element);
 * final Ty listOfVariable = new Ty(null, "List", List.of(variable));
 * final Ty listOfInt = new Ty(null, "List", List.of(new Ty(null, "Int", List.of())));
 * final Unifier<Ty> unifier = Unifier.of(table, structure);
 * unifier.unify(listOfVariable, listOfInt);
 * final Ty resolved = unifier.resolve(listOfVariable);
 * final String answer = resolved.name() + "<" + resolved.args().getFirst().name() + ">";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <ul>
 *     <li>{@link #asVariable(Object)} is non-null exactly for variable terms.</li>
 *     <li>{@code asVariable(fromVariable(v)).equals(v)} holds for every variable used with the table.</li>
 *     <li>If {@link #sameShape(Object, Object)} is true, both operands have equal non-negative arity.</li>
 *     <li>{@link #child(Object, int)} returns a non-null child for every index below the term's arity.</li>
 *     <li>{@link #withChildren(Object, List)} accepts a fresh unmodifiable list of exactly the term's arity and may
 *     retain that list.</li>
 *     <li>Error terms are poison leaves: they unify with every term and neither bind nor visit children.</li>
 * </ul>
 * Detectable violations cause {@link IllegalStateException} naming the callback before an atomic unification returns.
 *
 * <h2>Thread safety</h2>
 * <p>An implementation follows the thread-safety policy of its language's type model. The unifier invokes callbacks on
 * the table-confined calling thread only.
 *
 * @param <T> the language's type representation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Unifier
 */
@ApiStatus.OverrideOnly
public interface TypeStructure<T> {

    /**
     * Recognises an inference-variable term.
     *
     * @param type the non-null term to inspect
     * @return its variable handle, or {@code null} for a structural term
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    InferenceVar asVariable(@NotNull final T type);

    /**
     * Creates the language representation of an inference variable.
     *
     * @param variable the canonical or newly allocated variable
     * @return a non-null term recognised as the same variable
     * @throws NullPointerException if {@code variable} is {@code null}
     */
    @NotNull
    T fromVariable(@NotNull final InferenceVar variable);

    /**
     * Tests whether two non-variable, non-error terms have the same constructor or leaf shape.
     *
     * @param a the first structural term
     * @param b the second structural term
     * @return {@code true} when their children can be unified pairwise
     * @throws NullPointerException if either term is {@code null}
     */
    boolean sameShape(@NotNull final T a, @NotNull final T b);

    /**
     * Returns the number of ordered structural children.
     *
     * @param type the non-variable term to inspect
     * @return the non-negative child count
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int arity(@NotNull final T type);

    /**
     * Returns one structural child by zero-based index.
     *
     * @param type the non-variable term whose child is requested
     * @param index an index from zero, inclusive, to {@link #arity(Object)}, exclusive
     * @return the non-null child term
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the term's child range
     */
    @NotNull
    T child(@NotNull final T type, @Range(from = 0, to = Integer.MAX_VALUE) final int index);

    /**
     * Rebuilds a structural term with resolved children.
     *
     * <p>The unifier requests rebuilding only when at least one child differs by identity from the original. The
     * supplied list is a fresh unmodifiable snapshot and is never modified by the framework.
     *
     * @param type the original non-variable term
     * @param children the ordered replacement children, exactly matching the term's arity
     * @return the non-null rebuilt term
     * @throws NullPointerException if either argument or a child is {@code null}
     * @throws IllegalArgumentException if the child count does not match the term
     */
    @NotNull
    T withChildren(@NotNull final T type, @NotNull @Unmodifiable final List<T> children);

    /**
     * Tests whether a term is a poison value that should unify with everything.
     *
     * @param type the non-null term to inspect
     * @return {@code false} by default
     * @throws NullPointerException if {@code type} is {@code null}
     */
    default boolean isError(@NotNull final T type) {
        Objects.requireNonNull(type, "type");
        return false;
    }
}
