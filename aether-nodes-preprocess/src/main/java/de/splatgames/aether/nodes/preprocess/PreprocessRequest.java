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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds the root source and mutable run collaborators supplied to a preprocessing engine.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=preprocessRequest :
 * final SourceUnit root = SourceMap.create().addRoot(
 *         SourceText.of("main.conf", ""),
 *         ResourceId.parse("mem:/main.conf"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/main.conf", ""));
 * final Budget budget = Budget.defaults();
 * final PreprocessRequest request = PreprocessRequest
 *         .of(root, diagnostics)
 *         .withResolver(resolver)
 *         .withBudget(budget);
 * return (request.sources() == root.map())
 *         + " " + (request.cancellation() == Cancellation.NONE);
 * }
 * <!-- @formatter:on -->
 *
 * {@link #of(SourceUnit, Diagnostics)} starts with denied resource access, no external budget, and
 * {@link Cancellation#NONE}. Withers create independent request holders and retain all other configured references.
 *
 * <h2>Contract</h2>
 * At the start of a run, an engine wraps {@link #resolver()} in
 * {@link ResourceResolvers#snapshot(ResourceResolver)} unless the configured resolver already is a
 * {@link ResourceSnapshot}. This guarantees one content value per canonical resource during the run. When
 * {@link #budget()} is non-null, an engine observes {@link Cancellation#anyOf(Cancellation, Cancellation)} over the
 * configured cancellation and the budget's cancellation. Accessors expose exactly the configured collaborators.
 *
 * <p>Requests intentionally retain identity equality because diagnostics and budgets carry mutable run state.
 *
 * <h2>Thread safety</h2>
 * The holder is immutable, but {@link Diagnostics} and {@link Budget} are single-threaded mutable collaborators. A
 * request and its referenced collaborators are confined to one engine run and one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PreprocessReport
 */
public final class PreprocessRequest {

    /**
     * Stores the root source to preprocess.
     */
    @NotNull
    private final SourceUnit root;

    /**
     * Stores the run's single-threaded diagnostic collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Stores the unwrapped resolver configured by the caller.
     */
    @NotNull
    private final ResourceResolver resolver;

    /**
     * Stores the optional externally managed budget.
     */
    @Nullable
    private final Budget budget;

    /**
     * Stores the caller-provided cancellation signal.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Creates one immutable request holder.
     *
     * @param root the root source unit
     * @param diagnostics the open run collector
     * @param resolver the unwrapped resource resolver
     * @param budget the optional external budget
     * @param cancellation the caller cancellation signal
     * @throws NullPointerException if {@code root}, {@code diagnostics}, {@code resolver}, or {@code cancellation} is
     *         {@code null}
     */
    private PreprocessRequest(@NotNull final SourceUnit root,
            @NotNull final Diagnostics diagnostics,
            @NotNull final ResourceResolver resolver,
            @Nullable final Budget budget,
            @NotNull final Cancellation cancellation) {
        this.root = Objects.requireNonNull(root, "root");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.budget = budget;
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Creates a request with denied resource access, no budget, and no cancellation.
     *
     * @param root the root source unit
     * @param diagnostics the open run collector
     * @return a new request with safe defaults
     * @throws NullPointerException if {@code root} or {@code diagnostics} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static PreprocessRequest of(@NotNull final SourceUnit root,
            @NotNull final Diagnostics diagnostics) {
        return new PreprocessRequest(
                Objects.requireNonNull(root, "root"),
                Objects.requireNonNull(diagnostics, "diagnostics"),
                ResourceResolvers.denyAll(),
                null,
                Cancellation.NONE);
    }

    /**
     * Returns an independent holder using a different resource resolver.
     *
     * @param value the resolver an engine snapshots for the new run
     * @return a new request retaining all other values
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessRequest withResolver(@NotNull final ResourceResolver value) {
        return new PreprocessRequest(
                this.root,
                this.diagnostics,
                Objects.requireNonNull(value, "resolver"),
                this.budget,
                this.cancellation);
    }

    /**
     * Returns an independent holder using an optional external budget.
     *
     * @param value the external budget, or {@code null} to disable budget charging
     * @return a new request retaining all other values
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessRequest withBudget(@Nullable final Budget value) {
        return new PreprocessRequest(this.root, this.diagnostics, this.resolver, value, this.cancellation);
    }

    /**
     * Returns an independent holder using a different cancellation signal.
     *
     * @param value the cancellation signal observed by the engine
     * @return a new request retaining all other values
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public PreprocessRequest withCancellation(@NotNull final Cancellation value) {
        return new PreprocessRequest(this.root, this.diagnostics, this.resolver, this.budget,
                Objects.requireNonNull(value, "cancellation"));
    }

    /**
     * Returns the root source unit.
     *
     * @return the exact configured root
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit root() {
        return this.root;
    }

    /**
     * Returns the root's source map.
     *
     * @return the same instance as {@code root().map()}
     */
    @NotNull
    @Contract(pure = true)
    public SourceMap sources() {
        return this.root.map();
    }

    /**
     * Returns the run's diagnostic collector.
     *
     * @return the exact configured collector
     */
    @NotNull
    @Contract(pure = true)
    public Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the unwrapped configured resolver.
     *
     * @return the exact configured resolver
     */
    @NotNull
    @Contract(pure = true)
    public ResourceResolver resolver() {
        return this.resolver;
    }

    /**
     * Returns the optional external budget.
     *
     * @return the exact configured budget, or {@code null} when none is set
     */
    @Nullable
    @Contract(pure = true)
    public Budget budget() {
        return this.budget;
    }

    /**
     * Returns the caller-provided cancellation signal.
     *
     * @return the exact configured signal
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns a deterministic bounded summary without collaborator implementation names.
     *
     * @return the root and collaborator-state summary
     */
    @NotNull
    @Override
    public String toString() {
        final String resolverKind = this.resolver instanceof ResourceSnapshot ? "snapshot" : "custom";
        final String budgetKind = this.budget == null ? "none" : "set";
        final String cancellationKind = this.cancellation == Cancellation.NONE ? "none" : "set";
        return "PreprocessRequest[root=" + this.root
                + ", resolver=" + resolverKind
                + ", budget=" + budgetKind
                + ", cancellation=" + cancellationKind + ']';
    }
}
