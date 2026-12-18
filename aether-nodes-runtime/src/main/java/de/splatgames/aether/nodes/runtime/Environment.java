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

package de.splatgames.aether.nodes.runtime;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Provides ordered name-keyed lexical scopes for a direct or introductory interpreter.
 *
 * <p>A root environment starts with {@link #root()}, and {@link #child()} creates a lexical child without modifying its
 * parent. Definition affects only the current environment and keeps the first value for a duplicate name. Assignment
 * walks outward and updates the nearest binding. Lookup also selects the nearest binding; because a binding may hold
 * {@code null}, {@link #isBound(String)} distinguishes a null value from an absent name.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=environmentScopes :
 * final Environment root = Environment.root();
 * root.define("x", 1L);
 * final Environment child = root.child();
 * child.define("y", 2L);
 * child.assign("x", 3L);
 * return root.lookup("x") + " " + child.lookup("y") + " "
 *         + root.isBound("y") + " " + child.localNames();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Ordering and cost</h2>
 * Local names retain definition order. Duplicate definitions and assignments do not change that order. Parent walks are
 * iterative, use a constant Java stack and cost linear time in environment-chain depth. Languages that compile resolved
 * names should use {@link de.splatgames.aether.nodes.runtime.frame.Frame} slots, which avoid repeated name lookup.
 *
 * <h2>Thread safety</h2>
 * An environment chain is mutable and confined to one evaluation thread. Instances use identity equality. The bounded
 * string form reports only local-name count and depth, never guest names or values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.frame.SlotScope
 * @see de.splatgames.aether.nodes.runtime.frame.Frame
 */
public final class Environment {

    /**
     * Lexical parent, or {@code null} at the root.
     */
    @Nullable
    private final Environment parent;

    /**
     * Zero-based number of parent links to the root, used only by bounded rendering.
     */
    private final int depth;

    /**
     * Nullable local values in deterministic definition order.
     */
    @NotNull
    private final LinkedHashMap<String, Object> values = new LinkedHashMap<>();

    /**
     * Creates one environment at a known chain depth.
     *
     * @param parent lexical parent, or {@code null} for the root
     * @param depth non-negative depth from the root
     */
    private Environment(@Nullable final Environment parent, final int depth) {
        this.parent = parent;
        this.depth = depth;
    }

    /**
     * Creates an empty root environment.
     *
     * @return a new environment without a parent
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Environment root() {
        return new Environment(null, 0);
    }

    /**
     * Creates an empty lexical child whose parent is this environment.
     *
     * <p>The parent is not modified.
     *
     * @return a new child environment
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Environment child() {
        return new Environment(this, this.depth + 1);
    }

    /**
     * Returns the lexical parent when this is not a root.
     *
     * @return the parent environment, or {@code null} at the root
     */
    @Nullable
    public Environment parent() {
        return this.parent;
    }

    /**
     * Defines a name in this exact environment when it is not already local.
     *
     * <p>A duplicate keeps the first value and returns {@code false}. A same-named binding in an ancestor does not
     * block a local definition and is shadowed. Nullable values are bindings and participate in duplicate detection.
     *
     * @param name the non-null local name
     * @param value the value to bind, including {@code null}
     * @return {@code true} when a new local binding was added
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public boolean define(@NotNull final String name, @Nullable final Object value) {
        Objects.requireNonNull(name, "name");
        if (this.values.containsKey(name)) {
            return false;
        }
        this.values.put(name, value);
        return true;
    }

    /**
     * Assigns the nearest visible binding without creating a new one.
     *
     * <p>The walk starts in this environment and proceeds outward. An unbound name leaves every environment unchanged.
     * Assignment does not change local-name order.
     *
     * @param name the non-null name to assign
     * @param value the replacement value, including {@code null}
     * @return {@code true} when a visible binding was updated
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public boolean assign(@NotNull final String name, @Nullable final Object value) {
        Objects.requireNonNull(name, "name");
        Environment environment = this;
        while (environment != null) {
            if (environment.values.containsKey(name)) {
                environment.values.put(name, value);
                return true;
            }
            environment = environment.parent;
        }
        return false;
    }

    /**
     * Returns the nearest visible value.
     *
     * <p>{@code null} means either that the name is unbound or that its nearest binding contains {@code null}; use
     * {@link #isBound(String)} to distinguish those cases.
     *
     * @param name the non-null name to look up
     * @return the nearest value, or {@code null} when absent or null-bound
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public Object lookup(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        Environment environment = this;
        while (environment != null) {
            final Object value = environment.values.get(name);
            if (value != null || environment.values.containsKey(name)) {
                return value;
            }
            environment = environment.parent;
        }
        return null;
    }

    /**
     * Reports whether this environment or an ancestor binds a name, including to {@code null}.
     *
     * @param name the non-null name to test
     * @return {@code true} when a visible binding exists
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public boolean isBound(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        Environment environment = this;
        while (environment != null) {
            if (environment.values.containsKey(name)) {
                return true;
            }
            environment = environment.parent;
        }
        return false;
    }

    /**
     * Returns an immutable snapshot of names defined in this exact environment.
     *
     * <p>Names appear in definition order. The empty result may be a shared immutable list.
     *
     * @return immutable local names in definition order
     */
    @NotNull
    public @Unmodifiable List<String> localNames() {
        return List.copyOf(this.values.keySet());
    }

    /**
     * Returns a bounded description without guest names or values.
     *
     * @return the local-name count and lexical depth
     */
    @NotNull
    @Override
    public String toString() {
        return "Environment[names=" + this.values.size() + ", depth=" + this.depth + "]";
    }
}
