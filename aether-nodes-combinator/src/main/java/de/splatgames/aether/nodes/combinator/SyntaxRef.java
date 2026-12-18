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

package de.splatgames.aether.nodes.combinator;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Provides a set-once forward reference for recursive consuming syntax.
 *
 * <h2>Usage</h2>
 * A reference is created first, used while assembling the recursive definition, and then assigned exactly once before
 * creating a {@link Grammar}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=combinatorRecursion :
 * final SyntaxRef<String> type = Combinators.ref("type");
 * final Syntax<String> arguments = LT.then(type.separatedBy(COMMA),
 *         (ignored, values) -> "<" + String.join(",", values) + ">").followedBy(GT);
 * type.set(IDENT.then(arguments.optional(),
 *         (name, suffix) -> name + (suffix == null ? "" : suffix)));
 * return Grammar.of(VOCABULARY, type);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * The first {@link #set(Syntax)} call succeeds atomically. Every later call throws, including a concurrent losing call.
 * An unset reference, a directly self-referential definition and indirect left recursion are accepted while assembling
 * the graph and rejected with all other graph problems by {@link Grammar#of}. Assigning the reference to itself is
 * therefore valid construction and yields a definition error rather than a mutation error.
 *
 * <h2>Thread safety</h2>
 * Assignment and observation are thread-safe. A grammar snapshots the assigned definition while it is created and never
 * reads this reference again, so later parsing uses only the grammar's immutable compiled program.
 *
 * @param <T> the value produced by the referenced syntax
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Combinators#ref(String)
 * @see Grammar#of(de.splatgames.aether.nodes.kind.Vocabulary, OptionalSyntax)
 */
@ApiStatus.Experimental
public final class SyntaxRef<T> extends Syntax<T> {

    /**
     * Optional caller-provided name used in descriptions and definition errors.
     */
    @Nullable
    private final String name;

    /**
     * Set-once consuming definition.
     */
    @NotNull
    private final AtomicReference<Syntax<? extends T>> definition = new AtomicReference<>();

    /**
     * Creates an unset forward reference.
     *
     * @param name the caller-provided name, or {@code null} for a discovery-order name
     */
    SyntaxRef(@Nullable final String name) {
        this(new Node.RefNode(), name);
    }

    /**
     * Completes construction around a pre-created node so the node can bind this facade.
     *
     * @param node the unbound reference node
     * @param name the caller-provided name, or {@code null}
     */
    private SyntaxRef(@NotNull final Node.RefNode node, @Nullable final String name) {
        super(node);
        this.name = name;
        node.bind(this);
    }

    /**
     * Assigns the consuming definition exactly once.
     *
     * <p>The definition may be this reference or another syntax with a covariant value type. Recursive and unset graph
     * errors are diagnosed when a grammar is created.
     *
     * @param definition the consuming syntax entered through this reference
     * @throws NullPointerException if {@code definition} is {@code null}
     * @throws IllegalStateException if a definition was already assigned
     */
    public void set(@NotNull final Syntax<? extends T> definition) {
        Objects.requireNonNull(definition, "definition");
        if (!this.definition.compareAndSet(null, definition)) {
            throw new IllegalStateException("reference " + this.displayName() + " is already set");
        }
    }

    /**
     * Reports whether a definition has been assigned.
     *
     * @return {@code true} after the successful set operation
     */
    public boolean isSet() {
        return this.definition.get() != null;
    }

    /**
     * Returns the caller-provided reference name.
     *
     * @return the name passed to {@link Combinators#ref(String)}, or {@code null} for {@link Combinators#ref()}
     */
    @Nullable
    public String name() {
        return this.name;
    }

    /**
     * Returns the currently assigned syntax for one-time grammar compilation.
     *
     * @return the assigned definition, or {@code null} while unset
     */
    @Nullable
    Syntax<? extends T> definition() {
        return this.definition.get();
    }

    /**
     * Returns a stable name for mutation errors before discovery assigns an unnamed grammar name.
     *
     * @return the caller name or {@code unnamed}
     */
    @NotNull
    private String displayName() {
        return this.name == null ? "unnamed" : this.name;
    }

    /**
     * Returns a bounded summary of the name and assignment state without traversing the definition.
     *
     * @return {@code SyntaxRef[name, set]} or {@code SyntaxRef[name, unset]}
     */
    @NotNull
    @Override
    public String toString() {
        return "SyntaxRef[" + this.displayName() + ", " + (this.isSet() ? "set" : "unset") + ']';
    }
}
