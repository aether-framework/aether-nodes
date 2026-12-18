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

package de.splatgames.aether.nodes.runtime.frame;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.LinkedHashMap;
import java.util.Objects;

/**
 * Allocates deterministic frame slots and resolves lexical names while a guest function is compiled.
 *
 * <h2>Scopes and functions</h2>
 * An outer function starts with {@link #function(String)}. {@link #block()} creates a lexical child that shares the
 * function layout, while {@link #nestedFunction(String)} creates a new layout whose run-time frame links to the
 * enclosing function frame. Declarations are unique only within their own scope, so child scopes may shadow names.
 * Slots are appended in declaration order and are never reused when a block closes.
 *
 * <p>Resolution walks outward iteratively. Crossing blocks does not change a reference's depth. Each crossed function
 * boundary increments it, and a non-local resolution marks only the declaring layout's slot as captured.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=frameSlotResolution :
 * final SlotScope outer = SlotScope.function("outer");
 * final Declaration declared = outer.declare("value", null, SlotKind.PRIMITIVE);
 * final SlotScope nested = outer.nestedFunction("nested");
 * final VariableRef captured = nested.resolve("value");
 * nested.close();
 * outer.close();
 * return declared + " " + captured + " captured "
 *         + outer.layout().isCaptured(SlotKind.PRIMITIVE, 0);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Stack discipline</h2>
 * A scope owns at most one open child. While that child is open, declaration, resolution and child creation on the
 * parent fail. A parent cannot close before its child. Closing a function scope seals its layout; closing a block does
 * not. Closing an already closed scope is a no-op, and {@link #layout()} remains usable after close. These rules make
 * try-with-resources nesting deterministic and ensure every capture mark is written before a layout is sealed.
 *
 * <h2>Limits</h2>
 * Each function may allocate at most {@link #MAX_SLOTS} slots of each kind. A language accepting untrusted programs can
 * test {@code scope.layout().slots(kind) < SlotScope.MAX_SLOTS} before declaring and report its own diagnostic; direct
 * overflow is compiler misuse and throws {@link IllegalStateException}. It can likewise test
 * {@code scope.functionDepth() < SlotScope.MAX_FUNCTION_DEPTH} before creating a nested function. At most
 * {@link #MAX_FUNCTION_DEPTH} nested function levels may exist below the outermost function.
 *
 * <h2>Thread safety</h2>
 * A scope and its open descendants are confined to one compiling thread. Instances use identity equality. Resolution
 * costs linear time in lexical scope depth and uses a constant Java stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FrameLayout
 * @see VariableRef
 */
public final class SlotScope implements AutoCloseable {

    /**
     * Maximum number of slots of either kind in one function layout.
     */
    public static final int MAX_SLOTS = 65_536;

    /**
     * Maximum number of nested function levels below an outermost function.
     */
    public static final int MAX_FUNCTION_DEPTH = 65_535;

    /**
     * Lexical parent, or {@code null} for an outermost function.
     */
    @Nullable
    private final SlotScope parent;

    /**
     * Layout shared by this scope's enclosing function and all of its blocks.
     */
    @NotNull
    private final FrameLayout layout;

    /**
     * Whether leaving this scope for its parent crosses a function boundary.
     */
    private final boolean functionBoundary;

    /**
     * Number of function boundaries from the outermost function to this scope's function.
     */
    private final int functionDepth;

    /**
     * Declarations owned by this exact lexical scope.
     */
    @NotNull
    private final LinkedHashMap<String, Entry> names;

    /**
     * Currently open direct child, if any.
     */
    @Nullable
    private SlotScope openChild;

    /**
     * Whether this scope has completed its lifecycle.
     */
    private boolean closed;

    /**
     * Creates one lexical scope with an already selected function layout.
     *
     * @param parent the lexical parent, or {@code null} for an outermost function
     * @param layout the enclosing function layout
     * @param functionBoundary whether this scope introduces the layout
     * @param functionDepth the nesting depth of the enclosing function
     */
    private SlotScope(@Nullable final SlotScope parent,
                      @NotNull final FrameLayout layout,
                      final boolean functionBoundary,
                      final int functionDepth) {
        this.parent = parent;
        this.layout = layout;
        this.functionBoundary = functionBoundary;
        this.functionDepth = functionDepth;
        this.names = new LinkedHashMap<>();
    }

    /**
     * Creates an outermost function scope with a new empty frame layout.
     *
     * <p>A frame for the resulting layout normally has no parent. Closing the scope seals the layout before frame
     * construction.
     *
     * @param functionName the guest-visible function name
     * @return a new outermost function scope
     * @throws NullPointerException if {@code functionName} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static SlotScope function(@NotNull final String functionName) {
        Objects.requireNonNull(functionName, "functionName");
        return new SlotScope(null, new FrameLayout(functionName), true, 0);
    }

    /**
     * Creates a lexical child block in the same function layout.
     *
     * <p>Declarations in the block receive new slots from the shared layout. Closing the block does not seal that
     * layout.
     *
     * @return a new child block
     * @throws IllegalStateException if this scope is closed or already has an open child
     */
    @NotNull
    @Contract("-> new")
    public SlotScope block() {
        this.requireAvailable();
        final SlotScope child = new SlotScope(this, this.layout, false, this.functionDepth);
        this.openChild = child;
        return child;
    }

    /**
     * Creates a nested function scope with its own frame layout.
     *
     * <p>A frame using the resulting layout links to a frame of the enclosing function's layout. Blocks between the two
     * functions do not add a frame-parent level.
     *
     * @param functionName the nested function's guest-visible name
     * @return a new nested function scope
     * @throws NullPointerException if {@code functionName} is {@code null}
     * @throws IllegalStateException if this scope is closed, already has an open child, or the nested function would
     *         exceed {@link #MAX_FUNCTION_DEPTH}; use {@link #functionDepth()} to pre-check untrusted source
     */
    @NotNull
    @Contract("_ -> new")
    public SlotScope nestedFunction(@NotNull final String functionName) {
        Objects.requireNonNull(functionName, "functionName");
        this.requireAvailable();
        if (this.functionDepth == MAX_FUNCTION_DEPTH) {
            throw new IllegalStateException("function nesting exceeds 65535 levels below the outermost function");
        }
        final SlotScope child = new SlotScope(
                this, new FrameLayout(functionName), true, this.functionDepth + 1);
        this.openChild = child;
        return child;
    }

    /**
     * Declares a name in this exact lexical scope and allocates a slot when it is new.
     *
     * <p>A declaration of either slot kind conflicts with an earlier declaration of the same name in this scope. The
     * duplicate result retains the first declaration's span and consumes no slot. A declaration in an enclosing scope
     * does not conflict and is shadowed.
     *
     * @param name the lexical name to declare
     * @param span the declaration location, or {@code null} when unknown
     * @param kind the requested slot storage space
     * @return the allocated slot or the existing declaration conflict
     * @throws NullPointerException if {@code name} or {@code kind} is {@code null}
     * @throws IllegalStateException if this scope is closed, has an open child, or its function layout already contains
     *         {@link #MAX_SLOTS} slots of {@code kind}
     */
    @NotNull
    public Declaration declare(@NotNull final String name,
                               @Nullable final Span span,
                               @NotNull final SlotKind kind) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        this.requireAvailable();
        final Entry previous = this.names.get(name);
        if (previous != null) {
            return new Declaration.Duplicate(name, previous.span());
        }
        if (this.layout.slots(kind) == MAX_SLOTS) {
            throw new IllegalStateException(
                    "function " + this.layout.functionName() + " exceeds " + MAX_SLOTS + " " + kind + " slots");
        }
        final int slot = this.layout.add(kind, name);
        this.names.put(name, new Entry(kind, slot, span));
        return new Declaration.Declared(kind, slot);
    }

    /**
     * Resolves the nearest visible declaration of a lexical name.
     *
     * <p>The walk is iterative and costs linear time in lexical scope depth. A captured result marks the declaration's
     * layout before it is returned. A missing name is retained in an unresolved result; resolution never throws for an
     * undeclared guest-language name.
     *
     * @param name the lexical name to resolve
     * @return a local, captured or unresolved reference
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalStateException if this scope is closed or has an open child
     */
    @NotNull
    public VariableRef resolve(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        this.requireAvailable();
        SlotScope scope = this;
        int functionDistance = 0;
        while (scope != null) {
            final Entry entry = scope.names.get(name);
            if (entry != null) {
                if (functionDistance == 0) {
                    return new VariableRef.Local(entry.kind(), entry.slot());
                }
                scope.layout.markCaptured(entry.kind(), entry.slot());
                return new VariableRef.Captured(functionDistance, entry.kind(), entry.slot());
            }
            if (scope.functionBoundary && scope.parent != null) {
                functionDistance++;
            }
            scope = scope.parent;
        }
        return new VariableRef.Unresolved(name);
    }

    /**
     * Returns the layout of this scope's enclosing function.
     *
     * <p>The same instance is returned by a function scope and all of its blocks. It remains available after close and
     * is sealed exactly when its function scope closes.
     *
     * @return the enclosing function's layout
     */
    @NotNull
    public FrameLayout layout() {
        return this.layout;
    }

    /**
     * Returns the enclosing function's nesting depth below the outermost function.
     *
     * <p>The outermost function and all of its blocks have depth {@code 0}. A nested function and its blocks have one
     * greater depth than their enclosing function. The value remains available after close so a language can pre-check
     * {@code functionDepth() < MAX_FUNCTION_DEPTH} before reporting a nesting-limit diagnostic.
     *
     * @return the function nesting depth in {@code 0..65535}
     */
    public @Range(from = 0, to = MAX_FUNCTION_DEPTH) int functionDepth() {
        return this.functionDepth;
    }

    /**
     * Closes the scope and unregisters it from its lexical parent.
     *
     * <p>A second close is a no-op. Closing a function scope seals its layout. A failed close caused by an open child
     * leaves this scope open.
     *
     * @throws IllegalStateException if a child scope is still open
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        if (this.openChild != null) {
            throw new IllegalStateException("scope has an open child scope");
        }
        if (this.functionBoundary) {
            this.layout.seal();
        }
        this.closed = true;
        if (this.parent != null) {
            this.parent.openChild = null;
        }
    }

    /**
     * Returns a bounded scope description without declaration names or source spans.
     *
     * @return the scope kind, function name, local-name count and lifecycle state
     */
    @NotNull
    @Override
    public String toString() {
        final String kind = this.functionBoundary
                ? "function " + this.layout.functionName()
                : "block in " + this.layout.functionName();
        return "SlotScope[" + kind + ", names=" + this.names.size() + ", " + (this.closed ? "closed" : "open") + "]";
    }

    /**
     * Rejects use after close and parent use while a direct child remains open.
     *
     * @throws IllegalStateException if this scope is closed or has an open child
     */
    private void requireAvailable() {
        if (this.closed) {
            throw new IllegalStateException("scope is closed");
        }
        if (this.openChild != null) {
            throw new IllegalStateException("scope has an open child scope");
        }
    }

    /**
     * Retains one declaration's slot and optional source location for lookup.
     *
     * @param kind the allocated storage space
     * @param slot the allocated slot number
     * @param span the declaration span, or {@code null} when unknown
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Entry(@NotNull SlotKind kind, int slot, @Nullable Span span) {
    }
}
