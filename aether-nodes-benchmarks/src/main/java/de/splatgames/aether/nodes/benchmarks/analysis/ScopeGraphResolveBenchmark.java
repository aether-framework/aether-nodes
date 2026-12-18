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

package de.splatgames.aether.nodes.benchmarks.analysis;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.graph.BuildResult;
import de.splatgames.aether.nodes.analysis.graph.Candidate;
import de.splatgames.aether.nodes.analysis.graph.DeferredEdgeId;
import de.splatgames.aether.nodes.analysis.graph.LabelOrder;
import de.splatgames.aether.nodes.analysis.graph.PathPattern;
import de.splatgames.aether.nodes.analysis.graph.ResolutionPolicy;
import de.splatgames.aether.nodes.analysis.graph.ScopeGraph;
import de.splatgames.aether.nodes.analysis.graph.ScopeId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures frozen scope-graph lookup, candidate paths and deferred-import construction.
 *
 * <p>The full state contains one root, one hundred module scopes with sixteen value declarations each, a ninety-nine
 * scope block chain under every module, two star imports and one named import per module. Lookup rotates through module
 * states and pre-built names. Deferred construction builds a fresh root and one thousand module scopes per invocation.
 * Results are measurement data only and never gate correctness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(org.openjdk.jmh.annotations.Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class ScopeGraphResolveBenchmark {

    /**
     * Full benchmark module count.
     */
    private static final int MODULES = 100;

    /**
     * Full benchmark value declarations per module.
     */
    private static final int VALUES_PER_MODULE = 16;

    /**
     * Full benchmark block depth below each module.
     */
    private static final int BLOCK_DEPTH = 99;

    /**
     * Full benchmark deferred module count.
     */
    private static final int DEFERRED_MODULES = 1_000;

    /**
     * Lexical path and shadowing policy shared by every benchmark state.
     */
    @NotNull
    private static final ResolutionPolicy<EdgeLabel> LEXICAL = ResolutionPolicy.of(
            EdgeLabel.class,
            PathPattern.label(EdgeLabel.PARENT).star()
                    .then(PathPattern.anyOf(EdgeLabel.NAMED_IMPORT, EdgeLabel.STAR_IMPORT).optional()),
            LabelOrder.builder(EdgeLabel.class)
                    .declarationsWith()
                    .tier(EdgeLabel.NAMED_IMPORT)
                    .tier(EdgeLabel.STAR_IMPORT)
                    .tier(EdgeLabel.PARENT)
                    .build());

    /**
     * Module count selected for this state.
     */
    private final int moduleCount;

    /**
     * Value declarations per module selected for this state.
     */
    private final int valuesPerModule;

    /**
     * Block depth selected for this state.
     */
    private final int blockDepth;

    /**
     * Deferred module count selected for each build invocation.
     */
    private final int deferredModuleCount;

    /**
     * Frozen lookup graph prepared once per trial.
     */
    @NotNull
    private ScopeGraph<BenchmarkSymbol, EdgeLabel> graph = emptyGraph();

    /**
     * Deepest scope under each module.
     */
    @NotNull
    private ScopeId[] deepestScopes = {new ScopeId(0)};

    /**
     * Local names declared in deepest scopes.
     */
    @NotNull
    private Name[] localNames = {Name.of("placeholder")};

    /**
     * Names declared in each owning module.
     */
    @NotNull
    private Name[] parentNames = {Name.of("placeholder")};

    /**
     * Names declared behind each named import.
     */
    @NotNull
    private Name[] namedNames = {Name.of("placeholder")};

    /**
     * Names declared in the first star-import target.
     */
    @NotNull
    private Name[] starNames = {Name.of("placeholder")};

    /**
     * Absent lookup names.
     */
    @NotNull
    private Name[] missingNames = {Name.of("placeholder")};

    /**
     * Rotating lookup index.
     */
    private int index;

    /**
     * Creates the full JMH benchmark state.
     */
    public ScopeGraphResolveBenchmark() {
        this(MODULES, VALUES_PER_MODULE, BLOCK_DEPTH, DEFERRED_MODULES);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param moduleCount the positive module count
     * @param valuesPerModule the positive value count per module
     * @param blockDepth the positive nested block depth
     * @param deferredModuleCount the positive deferred module count
     * @throws IllegalArgumentException if a count is not positive
     */
    ScopeGraphResolveBenchmark(final int moduleCount,
            final int valuesPerModule,
            final int blockDepth,
            final int deferredModuleCount) {
        requirePositive(moduleCount, "moduleCount");
        requirePositive(valuesPerModule, "valuesPerModule");
        requirePositive(blockDepth, "blockDepth");
        requirePositive(deferredModuleCount, "deferredModuleCount");
        this.moduleCount = moduleCount;
        this.valuesPerModule = valuesPerModule;
        this.blockDepth = blockDepth;
        this.deferredModuleCount = deferredModuleCount;
    }

    /**
     * Builds the representative frozen graph once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final ScopeGraph.Builder<BenchmarkSymbol, EdgeLabel> builder = ScopeGraph.builder(EdgeLabel.class);
        final ScopeId root = builder.newScope("root");
        final ScopeId[] modules = new ScopeId[this.moduleCount];
        final ScopeId[] namedScopes = new ScopeId[this.moduleCount];
        this.deepestScopes = new ScopeId[this.moduleCount];
        this.localNames = new Name[this.moduleCount];
        this.parentNames = new Name[this.moduleCount];
        this.namedNames = new Name[this.moduleCount];
        this.starNames = new Name[this.moduleCount];
        this.missingNames = new Name[this.moduleCount];

        for (int module = 0; module < this.moduleCount; module++) {
            modules[module] = builder.newScope("module-" + module);
            namedScopes[module] = builder.newScope("named-" + module);
            builder.declare(root, new BenchmarkSymbol(
                    Name.of("module" + module), BenchmarkNamespace.MODULE, modules[module]));
            this.parentNames[module] = Name.of("m" + module + "v0");
            for (int declaration = 0; declaration < this.valuesPerModule; declaration++) {
                builder.declare(modules[module], new BenchmarkSymbol(
                        Name.of("m" + module + "v" + declaration), BenchmarkNamespace.VALUE, null));
            }
            this.namedNames[module] = Name.of("named" + module);
            builder.declare(namedScopes[module], new BenchmarkSymbol(
                    this.namedNames[module], BenchmarkNamespace.VALUE, null));
        }

        for (int module = 0; module < this.moduleCount; module++) {
            builder.edge(modules[module], EdgeLabel.PARENT, root);
            builder.edge(modules[module], EdgeLabel.NAMED_IMPORT, namedScopes[module]);
            builder.edge(
                    modules[module], EdgeLabel.STAR_IMPORT, modules[(module + 1) % this.moduleCount]);
            builder.edge(
                    modules[module], EdgeLabel.STAR_IMPORT, modules[(module + 7) % this.moduleCount]);
            ScopeId previous = modules[module];
            for (int depth = 0; depth < this.blockDepth; depth++) {
                final ScopeId block = builder.newScope("module-" + module + "-block-" + depth);
                builder.edge(block, EdgeLabel.PARENT, previous);
                previous = block;
            }
            final Name localName = Name.of("local" + module);
            builder.declare(previous, new BenchmarkSymbol(localName, BenchmarkNamespace.VALUE, null));
            this.deepestScopes[module] = previous;
            this.localNames[module] = localName;
            this.starNames[module] = Name.of(
                    "m" + ((module + 1) % this.moduleCount) + "v0");
            this.missingNames[module] = Name.of("missing" + module);
        }
        this.graph = builder.build().graph();
        this.index = 0;
    }

    /**
     * Resolves a declaration in the deepest lookup scope.
     *
     * @return a found result
     */
    @NotNull
    @Benchmark
    public Resolution<?> resolveLocal() {
        final int selected = this.nextIndex();
        return this.graph.resolve(
                this.deepestScopes[selected], this.localNames[selected], BenchmarkNamespace.VALUE, LEXICAL);
    }

    /**
     * Resolves a declaration through the complete parent chain.
     *
     * @return a found result
     */
    @NotNull
    @Benchmark
    public Resolution<?> resolveThroughParents() {
        final int selected = this.nextIndex();
        return this.graph.resolve(
                this.deepestScopes[selected], this.parentNames[selected], BenchmarkNamespace.VALUE, LEXICAL);
    }

    /**
     * Resolves a declaration through a named import after the parent chain.
     *
     * @return a found result
     */
    @NotNull
    @Benchmark
    public Resolution<?> resolveNamedImport() {
        final int selected = this.nextIndex();
        return this.graph.resolve(
                this.deepestScopes[selected], this.namedNames[selected], BenchmarkNamespace.VALUE, LEXICAL);
    }

    /**
     * Resolves a declaration through a star import after the parent chain.
     *
     * @return a found result
     */
    @NotNull
    @Benchmark
    public Resolution<?> resolveStarImport() {
        final int selected = this.nextIndex();
        return this.graph.resolve(
                this.deepestScopes[selected], this.starNames[selected], BenchmarkNamespace.VALUE, LEXICAL);
    }

    /**
     * Resolves an absent name without forcing lazy suggestions.
     *
     * @return a missing result
     */
    @NotNull
    @Benchmark
    public Resolution<?> resolveMissing() {
        final int selected = this.nextIndex();
        return this.graph.resolve(
                this.deepestScopes[selected], this.missingNames[selected], BenchmarkNamespace.VALUE, LEXICAL);
    }

    /**
     * Resolves a star-imported declaration and retains its first path.
     *
     * @return a non-empty candidate list
     */
    @NotNull
    @Benchmark
    public List<? extends Candidate<?, ?>> candidatesStarImport() {
        final int selected = this.nextIndex();
        return this.graph.candidates(
                this.deepestScopes[selected], this.starNames[selected], BenchmarkNamespace.VALUE, 0, LEXICAL);
    }

    /**
     * Builds a fresh graph whose module imports are all deferred name lookups.
     *
     * @return the converged build result
     */
    @NotNull
    @Benchmark
    public BuildResult<?, ?> buildWithDeferredImports() {
        final ScopeGraph.Builder<BenchmarkSymbol, EdgeLabel> builder = ScopeGraph.builder(EdgeLabel.class);
        final ScopeId root = builder.newScope("root");
        final ScopeId[] modules = new ScopeId[this.deferredModuleCount];
        for (int module = 0; module < this.deferredModuleCount; module++) {
            modules[module] = builder.newScope("module-" + module);
            builder.declare(root, new BenchmarkSymbol(
                    Name.of("module" + module), BenchmarkNamespace.MODULE, modules[module]));
            builder.edge(modules[module], EdgeLabel.PARENT, root);
        }
        for (int module = 0; module < this.deferredModuleCount; module++) {
            final ScopeId from = modules[module];
            final Name targetName = Name.of("module" + ((module + 1) % this.deferredModuleCount));
            final DeferredEdgeId unused = builder.deferredEdge(from, EdgeLabel.STAR_IMPORT, view -> {
                final Resolution<BenchmarkSymbol> resolution = view.resolve(
                        from, targetName, BenchmarkNamespace.MODULE, 0, LEXICAL);
                return resolution instanceof Resolution.Found<BenchmarkSymbol>(final BenchmarkSymbol symbol)
                        ? symbol.body()
                        : null;
            });
        }
        return builder.build();
    }

    /**
     * Advances and returns a module index.
     *
     * @return an index from zero through the module count minus one
     */
    private int nextIndex() {
        final int current = this.index;
        this.index = current == Integer.MAX_VALUE ? 0 : current + 1;
        return current % this.moduleCount;
    }

    /**
     * Rejects a non-positive smoke-test size.
     *
     * @param value the supplied size
     * @param name the parameter name
     * @throws IllegalArgumentException if {@code value} is not positive
     */
    private static void requirePositive(final int value, @NotNull final String name) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
    }

    /**
     * Creates a harmless initial graph before JMH setup runs.
     *
     * @return an empty frozen graph
     */
    @NotNull
    private static ScopeGraph<BenchmarkSymbol, EdgeLabel> emptyGraph() {
        return ScopeGraph.<BenchmarkSymbol, EdgeLabel>builder(EdgeLabel.class).build().graph();
    }

    /**
     * Scope-graph edge labels used by the benchmark policy.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum EdgeLabel {
        /**
         * Lexical parent edge.
         */
        PARENT,
        /**
         * Named import edge.
         */
        NAMED_IMPORT,
        /**
         * Star import edge.
         */
        STAR_IMPORT
    }

    /**
     * Benchmark namespaces.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum BenchmarkNamespace implements Namespace {
        /**
         * Ordinary value namespace.
         */
        VALUE,
        /**
         * Module namespace.
         */
        MODULE
    }

    /**
     * Minimal immutable benchmark symbol with an optional module body.
     *
     * @param name declaration name
     * @param namespace declaration namespace
     * @param body module body, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BenchmarkSymbol(@NotNull Name name,
            @NotNull Namespace namespace,
            @Nullable ScopeId body) implements Symbol {
    }
}
