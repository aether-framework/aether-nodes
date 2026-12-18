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
import de.splatgames.aether.nodes.analysis.scope.LexicalEnv;
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Measures exact lookup and declaration in representative lexical scope shapes.
 *
 * <p>The full state contains 1,024 root declarations, eight child scopes with 16 declarations each, and a persistent
 * environment with 64 bindings. Lookup names are pre-built and rotated so the compiler cannot fold a fixed lookup.
 * {@link #declareAndFreeze()} builds and freezes a fresh 256-declaration scope per invocation. The {@link #hygiene}
 * parameter compares the identity fast path with an active policy that preserves contexts while forcing normalization.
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
public class ScopeResolveBenchmark {

    /**
     * Full benchmark root declaration count.
     */
    private static final int ROOT_DECLARATIONS = 1_024;

    /**
     * Full benchmark child-scope depth.
     */
    private static final int CHILD_DEPTH = 8;

    /**
     * Full benchmark declarations per child scope.
     */
    private static final int CHILD_DECLARATIONS = 16;

    /**
     * Full benchmark persistent binding count.
     */
    private static final int LEXICAL_BINDINGS = 64;

    /**
     * Full benchmark fresh declaration count.
     */
    private static final int DECLARATIONS_TO_BUILD = 256;

    /**
     * Active identity normalization used to measure hook dispatch.
     */
    @NotNull
    private static final Hygiene ACTIVE = new ActiveHygiene();

    /**
     * JMH-selected hygiene mode.
     */
    @NotNull
    @Param({"NONE", "ACTIVE"})
    public String hygiene = "NONE";

    /**
     * Root declaration count selected for this state.
     */
    private final int rootDeclarationCount;

    /**
     * Child depth selected for this state.
     */
    private final int childDepth;

    /**
     * Declarations per child selected for this state.
     */
    private final int childDeclarationCount;

    /**
     * Persistent binding count selected for this state.
     */
    private final int lexicalBindingCount;

    /**
     * Fresh declaration count selected for this state.
     */
    private final int declarationBuildCount;

    /**
     * Resolved hygiene policy prepared during setup.
     */
    @NotNull
    private Hygiene selectedHygiene = Hygiene.NONE;

    /**
     * Innermost scope prepared during setup.
     */
    @NotNull
    private Scope<BenchmarkSymbol> innermost = Scope.<BenchmarkSymbol>root().freeze();

    /**
     * Persistent environment prepared during setup.
     */
    @NotNull
    private LexicalEnv<BenchmarkSymbol> environment = LexicalEnv.empty();

    /**
     * Names declared in the innermost child.
     */
    @NotNull
    private Name[] innermostNames = {Name.of("placeholder")};

    /**
     * Names declared in the root.
     */
    @NotNull
    private Name[] rootNames = {Name.of("placeholder")};

    /**
     * Names absent from every scope.
     */
    @NotNull
    private Name[] missingNames = {Name.of("placeholder")};

    /**
     * Equal pre-built names selecting the middle persistent binding.
     */
    @NotNull
    private Name[] lexicalNames = {Name.of("placeholder")};

    /**
     * Rotating lookup index shared by benchmark methods.
     */
    private int index;

    /**
     * Creates the full JMH benchmark state.
     */
    public ScopeResolveBenchmark() {
        this(ROOT_DECLARATIONS, CHILD_DEPTH, CHILD_DECLARATIONS, LEXICAL_BINDINGS, DECLARATIONS_TO_BUILD);
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Creates bounded state for the package-local smoke test.
     *
     * @param rootDeclarationCount the positive root declaration count
     * @param childDepth the positive number of child scopes
     * @param childDeclarationCount the positive declaration count in each child
     * @param lexicalBindingCount the positive persistent binding count
     * @param declarationBuildCount the positive fresh declaration count
     * @throws IllegalArgumentException if a count is not positive
     */
    ScopeResolveBenchmark(final int rootDeclarationCount,
            final int childDepth,
            final int childDeclarationCount,
            final int lexicalBindingCount,
            final int declarationBuildCount) {
        requirePositive(rootDeclarationCount, "rootDeclarationCount");
        requirePositive(childDepth, "childDepth");
        requirePositive(childDeclarationCount, "childDeclarationCount");
        requirePositive(lexicalBindingCount, "lexicalBindingCount");
        requirePositive(declarationBuildCount, "declarationBuildCount");
        this.rootDeclarationCount = rootDeclarationCount;
        this.childDepth = childDepth;
        this.childDeclarationCount = childDeclarationCount;
        this.lexicalBindingCount = lexicalBindingCount;
        this.declarationBuildCount = declarationBuildCount;
    }

    /**
     * Builds all deterministic benchmark state once per trial.
     *
     * @throws IllegalArgumentException if {@link #hygiene} is neither {@code NONE} nor {@code ACTIVE}
     */
    @Setup(Level.Trial)
    public void setUp() {
        this.selectedHygiene = switch (this.hygiene) {
            case "NONE" -> Hygiene.NONE;
            case "ACTIVE" -> ACTIVE;
            default -> throw new IllegalArgumentException("unknown hygiene mode: " + this.hygiene);
        };
        final Scope<BenchmarkSymbol> root = Scope.root(this.selectedHygiene);
        this.rootNames = new Name[this.rootDeclarationCount];
        for (int declaration = 0; declaration < this.rootDeclarationCount; declaration++) {
            final Name name = Name.of("v" + declaration);
            this.rootNames[declaration] = name;
            root.declare(new BenchmarkSymbol(name, BenchmarkNamespace.VALUE));
        }
        root.freeze();

        Scope<BenchmarkSymbol> current = root;
        for (int level = 0; level < this.childDepth; level++) {
            final Scope<BenchmarkSymbol> child = current.child();
            final Name[] levelNames = new Name[this.childDeclarationCount];
            for (int declaration = 0; declaration < this.childDeclarationCount; declaration++) {
                final Name name = Name.of("c" + level + "_" + declaration);
                levelNames[declaration] = name;
                child.declare(new BenchmarkSymbol(name, BenchmarkNamespace.VALUE));
            }
            child.freeze();
            current = child;
            if (level == this.childDepth - 1) {
                this.innermostNames = levelNames;
            }
        }
        this.innermost = current;

        LexicalEnv<BenchmarkSymbol> lexical = LexicalEnv.over(root);
        for (int binding = 0; binding < this.lexicalBindingCount; binding++) {
            final Name name = Name.of("l" + binding);
            lexical = lexical.with(new BenchmarkSymbol(name, BenchmarkNamespace.VALUE));
        }
        this.environment = lexical;
        this.lexicalNames = new Name[Math.max(16, this.lexicalBindingCount)];
        final String middleName = "l" + this.lexicalBindingCount / 2;
        for (int lookup = 0; lookup < this.lexicalNames.length; lookup++) {
            this.lexicalNames[lookup] = Name.of(middleName);
        }
        this.missingNames = new Name[Math.max(16, this.childDeclarationCount)];
        for (int missing = 0; missing < this.missingNames.length; missing++) {
            this.missingNames[missing] = Name.of("missing" + missing);
        }
        this.index = 0;
    }

    /**
     * Resolves a declaration from the innermost scope.
     *
     * @return a found result
     */
    @NotNull
    @Benchmark
    public Resolution<?> resolveInnermost() {
        return this.innermost.resolve(this.next(this.innermostNames), BenchmarkNamespace.VALUE);
    }

    /**
     * Resolves a root declaration through every child scope.
     *
     * @return a found result
     */
    @NotNull
    @Benchmark
    public Resolution<?> resolveRoot() {
        return this.innermost.resolve(this.next(this.rootNames), BenchmarkNamespace.VALUE);
    }

    /**
     * Resolves an absent name without forcing its lazy suggestions.
     *
     * @return a missing result retaining its suggestion supplier
     */
    @NotNull
    @Benchmark
    public Resolution<?> resolveMissing() {
        return this.innermost.resolve(this.next(this.missingNames), BenchmarkNamespace.VALUE);
    }

    /**
     * Resolves the middle persistent binding through rotating equal name instances.
     *
     * @return a found result
     */
    @NotNull
    @Benchmark
    public Resolution<?> lexicalEnvMiddle() {
        return this.environment.resolve(this.next(this.lexicalNames), BenchmarkNamespace.VALUE);
    }

    /**
     * Builds and freezes a fresh order-independent scope.
     *
     * @return the frozen scope with the configured declaration count
     */
    @NotNull
    @Benchmark
    public Scope<?> declareAndFreeze() {
        final Scope<BenchmarkSymbol> scope = Scope.root(this.selectedHygiene);
        for (int declaration = 0; declaration < this.declarationBuildCount; declaration++) {
            scope.declare(new BenchmarkSymbol(Name.of("d" + declaration), BenchmarkNamespace.VALUE));
        }
        return scope.freeze();
    }

    /**
     * Returns a rotating name from an array.
     *
     * @param names the non-empty name array
     * @return one pre-built name
     */
    @NotNull
    private Name next(@NotNull final Name[] names) {
        return names[this.nextIndex(names.length)];
    }

    /**
     * Advances the rotation and returns an index in one array's bounds.
     *
     * @param length the positive array length
     * @return an index from zero to {@code length - 1}
     */
    private int nextIndex(final int length) {
        final int current = this.index;
        this.index = current == Integer.MAX_VALUE ? 0 : current + 1;
        return current % length;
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
     * Namespace used by every benchmark declaration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum BenchmarkNamespace implements Namespace {
        /**
         * Ordinary value namespace.
         */
        VALUE
    }

    /**
     * Minimal immutable benchmark symbol.
     *
     * @param name the declaration name
     * @param namespace the declaration namespace
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BenchmarkSymbol(@NotNull Name name, @NotNull BenchmarkNamespace namespace) implements Symbol {
    }

    /**
     * Active normalization policy that preserves every syntax context.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ActiveHygiene implements Hygiene {

        /**
         * Creates the stateless policy.
         */
        private ActiveHygiene() {
        }

        /**
         * Returns the supplied context unchanged.
         *
         * @param context the syntax context
         * @param namespace the non-null namespace
         * @return {@code context}
         */
        @Override
        public int normalize(final int context, @NotNull final Object namespace) {
            return context;
        }
    }
}
