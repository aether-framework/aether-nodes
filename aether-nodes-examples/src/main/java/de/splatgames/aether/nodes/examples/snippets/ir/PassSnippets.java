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

package de.splatgames.aether.nodes.examples.snippets.ir;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.graph.Dominators;
import de.splatgames.aether.nodes.ir.pass.Analysis;
import de.splatgames.aether.nodes.ir.pass.AnalysisCache;
import de.splatgames.aether.nodes.ir.pass.AnalysisContext;
import de.splatgames.aether.nodes.ir.pass.AnalysisSet;
import de.splatgames.aether.nodes.ir.pass.CfgAnalyses;
import de.splatgames.aether.nodes.ir.pass.Pass;
import de.splatgames.aether.nodes.ir.pass.PassContext;
import de.splatgames.aether.nodes.ir.pass.PassPipeline;
import de.splatgames.aether.nodes.ir.pass.PassRunResult;
import de.splatgames.aether.nodes.ir.pass.PreservedAnalyses;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Set;

/**
 * Supplies complete analysis-cache and pass-pipeline examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PassSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private PassSnippets() {
    }

    /**
     * Computes one dominator result and demonstrates identity-preserving cache hits.
     *
     * @return {@code true}
     */
    public static boolean analysisCacheHit() {
        final DemoFunction function = function();
        // @formatter:off
        // @start region="analysisCacheHit"
        final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
        final Analysis<DemoFunction, Dominators> dominators =
                CfgAnalyses.dominators(DemoFunction::cfg);
        final Dominators first = analyses.get(dominators, function);
        final Dominators second = analyses.get(dominators, function);
        return first == second;
        // @end
        // @formatter:on
    }

    /**
     * Drops a cached result after a conservative mutation claim.
     *
     * @return {@code true}
     */
    public static boolean passInvalidation() {
        final DemoFunction function = function();
        // @formatter:off
        // @start region="passInvalidation"
        final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
        final Analysis<DemoFunction, Dominators> dominators =
                CfgAnalyses.dominators(DemoFunction::cfg);
        analyses.get(dominators, function);
        analyses.invalidate(function, PreservedAnalyses.none());
        return analyses.cached(dominators, function) == null;
        // @end
        // @formatter:on
    }

    /**
     * Builds and runs one verified pass pipeline.
     *
     * @return {@code COMPLETED:1}
     */
    @NotNull
    public static String passPipelineRun() {
        final DemoFunction function = function();
        final Diagnostics diagnostics = Diagnostics.create();
        // @formatter:off
        // @start region="passPipelineRun"
        final AnalysisCache<DemoFunction> analyses = AnalysisCache.create(DemoFunction::name);
        final PassPipeline<DemoFunction> passes = PassPipeline.<DemoFunction>builder()
                .add(new RenumberNothing())
                .verifyPreserved(true)
                .build();
        final PassRunResult result = passes.run(function, analyses, diagnostics);
        return result.completed() ? "COMPLETED:" + result.timings().size() : "FAILED";
        // @end
        // @formatter:on
    }

    /**
     * Combines independent property claims for an analysis depending on both properties.
     *
     * @return {@code true}
     */
    public static boolean preservedAnalysesCombine() {
        // @formatter:off
        // @start region="preservedAnalysesCombine"
        final AnalysisSet types = AnalysisSet.named("types");
        final AnalysisSet symbols = AnalysisSet.named("symbols");
        final Analysis<Object, Integer> analysis = new Analysis<>() {
            @NotNull
            @Override
            public String name() {
                return "typed-symbols";
            }

            @NotNull
            @Override
            public Integer compute(@NotNull final AnalysisContext<Object> context,
                    @NotNull final Object unit) {
                return 1;
            }

            @NotNull
            @Override
            public Set<AnalysisSet> sets() {
                return Set.of(types, symbols);
            }
        };
        final PreservedAnalyses preserved = PreservedAnalyses.ofSets(types)
                .and(PreservedAnalyses.ofSets(symbols));
        return preserved.preserves(analysis);
        // @end
        // @formatter:on
    }

    /**
     * Creates a complete one-block demo function.
     *
     * @return the new function
     */
    @NotNull
    private static DemoFunction function() {
        final Cfg<DemoInst> cfg = Cfg.create(new DemoInstructions());
        cfg.append(cfg.entry(), new DemoInst.Return(cfg.addParameter(cfg.entry())));
        return new DemoFunction("main", cfg);
    }
}

/**
 * Pairs a stable function name with one mutable demo CFG.
 *
 * @param name stable function id
 * @param cfg mutable CFG
 * @author Erik Pförtner
 * @since 0.1.0
 */
record DemoFunction(@NotNull String name, @NotNull Cfg<DemoInst> cfg) {

    /**
     * Validates the reference components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    DemoFunction {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(cfg, "cfg");
    }
}

/**
 * Keeps identity-keyed analyses in stable fields for reuse by every cache lookup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DemoPassAnalyses {

    // @formatter:off
    // @start region="analysisDeclaration"
    /**
     * Shared dominator analysis used as one identity key.
     */
    static final Analysis<DemoFunction, Dominators> DOMINATORS =
            CfgAnalyses.dominators(DemoFunction::cfg);
    // @end
    // @formatter:on

    /**
     * Prevents construction of the static analysis container.
     */
    private DemoPassAnalyses() {
    }
}

// @formatter:off
// @start region="passImplementation"
/**
 * Demonstrates a pass that makes no changes and therefore preserves every result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RenumberNothing implements Pass<DemoFunction> {

    /**
     * Returns the stable example pass name.
     *
     * @return {@code renumber-nothing}
     */
    @NotNull
    @Override
    public String name() {
        return "renumber-nothing";
    }

    /**
     * Leaves the unit untouched.
     *
     * @param context active pass context
     * @param unit current demo function
     * @return every prior result preserved
     */
    @NotNull
    @Override
    public PreservedAnalyses run(@NotNull final PassContext<DemoFunction> context,
            @NotNull final DemoFunction unit) {
        return PreservedAnalyses.all();
    }
}
// @end
// @formatter:on
