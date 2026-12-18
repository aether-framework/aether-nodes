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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plays a compact script as a minimal preprocessing engine around {@link ConditionalStack}.
 *
 * <p>Every script directive is passed to the stack in active and skipped text alike. An include frame is entered only
 * while active. Activity is sampled after each processed directive for its following body line, and diagnostics are
 * reduced to deterministic structural strings. Instances are mutable, reusable, and confined to one test thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptDriver {

    /**
     * Bounds the number of distinct diagnostics whose compact description is retained.
     */
    private static final int MAX_CACHED_DESCRIPTIONS = 65_536;

    /**
     * Retains the compact description of each distinct diagnostic value seen by any driver.
     */
    @NotNull
    private static final ConcurrentHashMap<Diagnostic, String> DESCRIPTIONS = new ConcurrentHashMap<>();

    /**
     * Stores the immutable parsed script.
     */
    @NotNull
    private final ConditionalScript script;

    /**
     * Stores the final conditional depth of the latest run.
     */
    private int finalDepth = -1;

    /**
     * Stores the final frame depth of the latest run.
     */
    private int finalFrameDepth = -1;

    /**
     * Stores the final innermost opener of the latest run.
     */
    @Nullable
    private Span finalInnermostOpener;

    /**
     * Stores how many frames the latest run actually entered.
     */
    private int enteredFrames;

    /**
     * Stores materialized unit lengths by source-unit index for the latest run.
     */
    @NotNull
    private List<Integer> unitLengths = List.of();

    /**
     * Creates a driver for one parsed script.
     *
     * @param script the immutable bounded script
     * @throws NullPointerException if {@code script} is {@code null}
     */
    public ScriptDriver(@NotNull final ConditionalScript script) {
        this.script = Objects.requireNonNull(script, "script");
    }

    /**
     * Runs the script from a fresh source map, collector, stack, and host.
     *
     * @return the complete externally comparable observation
     */
    @NotNull
    public Observation run() {
        return this.run(this.script.build(SourceMap.create()));
    }

    /**
     * Runs the script from an already materialized frame tree with a fresh collector, stack, and host.
     *
     * <p>The stack only reads the tree's units and directive lines, so the tree may be shared with
     * {@link ConditionalReference#observe(ConditionalScript, ConditionalScript.BuiltFrame)}; the observation is the
     * one {@link #run()} returns.
     *
     * @param root the frame tree this driver's script materialized into a fresh source map
     * @return the complete externally comparable observation
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    public Observation run(@NotNull final ConditionalScript.BuiltFrame root) {
        Objects.requireNonNull(root, "root");
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessLimits limits = PreprocessLimits.defaults()
                .withMaxConditionalNesting(this.script.maxConditionalNesting());
        final ConditionalStack stack = new ConditionalStack(
                de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords.c(), limits, diagnostics);
        final ScriptHost host = new ScriptHost(diagnostics);
        host.attach(stack);
        final ArrayList<Boolean> activity = new ArrayList<>();
        final ArrayList<Integer> lengths = new ArrayList<>();
        collectLengths(root, lengths);
        this.enteredFrames = 0;
        this.play(root, stack, host, activity);
        this.finalDepth = stack.depth();
        this.finalFrameDepth = stack.frameDepth();
        this.finalInnermostOpener = stack.innermostOpener();
        this.unitLengths = List.copyOf(lengths);
        final DiagnosticList reported = diagnostics.finish();
        return new Observation(
                activity,
                stack.inactiveRanges(),
                compactDiagnostics(reported),
                host.log(),
                host.state());
    }

    /**
     * Runs a minimal line-oriented driver with an unknown directive between a false opener and its terminator.
     *
     * <p>The non-conditional line is presented to unknown-directive reporting only when the stack says it is active,
     * matching the condition an engine applies before dispatching ordinary directives.
     *
     * @return the observation after the skipped unknown directive
     */
    @NotNull
    static Observation runSkippedUnknownDirective() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("script", "#if F\n#bogus\n#endif\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = new ConditionalStack(
                de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords.c(),
                PreprocessLimits.defaults(),
                diagnostics);
        final ScriptHost host = new ScriptHost(diagnostics);
        host.attach(stack);
        final DirectiveLine opener = DirectiveLine.of(unit, unit.span(0, 5), unit.span(1, 3));
        final DirectiveLine unknown = DirectiveLine.of(unit, unit.span(6, 12), unit.span(7, 12));
        final DirectiveLine terminator = DirectiveLine.of(unit, unit.span(13, 19), unit.span(14, 19));
        stack.enterUnit(unit);
        final ConditionalDirective ifKind = Objects.requireNonNull(stack.classify(opener.name()), "script if kind");
        stack.apply(ifKind, opener, 6, host);
        if (stack.isActive()) {
            DirectiveReporting.unknownDirective(diagnostics, UnknownDirectivePolicy.ERROR, unknown);
        }
        final ConditionalDirective endifKind = Objects.requireNonNull(
                stack.classify(terminator.name()), "script endif kind");
        stack.apply(endifKind, terminator, 20, host);
        stack.exitUnit();
        return new Observation(
                List.of(),
                stack.inactiveRanges(),
                compactDiagnostics(diagnostics.finish()),
                host.log(),
                host.state());
    }

    /**
     * Returns the final conditional depth of the latest run.
     *
     * @return the final depth, or {@code -1} before the first run
     */
    @Range(from = -1, to = Integer.MAX_VALUE)
    public int finalDepth() {
        return this.finalDepth;
    }

    /**
     * Returns the final source-unit frame depth of the latest run.
     *
     * @return the final frame depth, or {@code -1} before the first run
     */
    @Range(from = -1, to = Integer.MAX_VALUE)
    public int finalFrameDepth() {
        return this.finalFrameDepth;
    }

    /**
     * Returns the final innermost opener of the latest run.
     *
     * @return the final opener, or {@code null} before a run or when no group remains
     */
    @Nullable
    public Span finalInnermostOpener() {
        return this.finalInnermostOpener;
    }

    /**
     * Returns how many root and include frames the latest run entered.
     *
     * @return zero before a run, otherwise a positive entered-frame count
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int enteredFrames() {
        return this.enteredFrames;
    }

    /**
     * Returns materialized source-unit lengths indexed by source id.
     *
     * @return an unmodifiable list, empty before the first run
     */
    @NotNull
    public @Unmodifiable List<Integer> unitLengths() {
        return this.unitLengths;
    }

    /**
     * Plays one entered frame and recursively enters active include items.
     *
     * @param frame the materialized frame
     * @param stack the stack under test
     * @param host the literal host
     * @param activity the body-line activity accumulator
     */
    private void play(@NotNull final ConditionalScript.BuiltFrame frame,
            @NotNull final ConditionalStack stack,
            @NotNull final ScriptHost host,
            @NotNull final List<Boolean> activity) {
        stack.enterUnit(frame.unit());
        this.enteredFrames++;
        for (final ConditionalScript.BuiltItem item : frame.items()) {
            if (item instanceof ConditionalScript.BuiltDirective directive) {
                final ConditionalDirective kind = Objects.requireNonNull(
                        stack.classify(directive.line().name()), "script directive must classify");
                stack.apply(kind, directive.line(), directive.resume(), host);
                activity.add(stack.isActive());
            } else if (stack.isActive()) {
                final ConditionalScript.BuiltInclude include = (ConditionalScript.BuiltInclude) item;
                this.play(include.frame(), stack, host, activity);
            }
        }
        stack.exitUnit();
    }

    /**
     * Records every materialized unit length at its dense source index.
     *
     * @param frame the materialized frame tree
     * @param lengths the mutable dense length table
     */
    private static void collectLengths(@NotNull final ConditionalScript.BuiltFrame frame,
            @NotNull final List<Integer> lengths) {
        while (lengths.size() <= frame.unit().index()) {
            lengths.add(0);
        }
        lengths.set(frame.unit().index(), frame.unit().length());
        for (final ConditionalScript.BuiltItem item : frame.items()) {
            if (item instanceof ConditionalScript.BuiltInclude include) {
                collectLengths(include.frame(), lengths);
            }
        }
    }

    /**
     * Reduces retained diagnostics to code, anchor, primary message, and secondary-label strings.
     *
     * @param diagnostics the retained diagnostics in emission order
     * @return immutable compact descriptions in the same order
     */
    @NotNull
    static List<String> compactDiagnostics(@NotNull final DiagnosticList diagnostics) {
        final ArrayList<String> result = new ArrayList<>(diagnostics.size());
        for (int index = 0; index < diagnostics.size(); index++) {
            result.add(compact(diagnostics.get(index)));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the compact description of one diagnostic, formatting each distinct diagnostic value only once.
     *
     * <p>{@link #describe(Diagnostic)} reads only the code, the labels and the primary message, and
     * {@link Diagnostic#equals(Object)} compares all three, so equal diagnostics describe to equal text and a cached
     * description is exactly the text a fresh formatting would produce. A diagnostic whose rendered message, anchor or
     * secondary label differs is a different value and misses the cache. Exhaustive tables repeat a few thousand
     * distinct diagnostics hundreds of thousands of times; with the cache each repetition costs one lookup on the hash
     * the collector already computed for deduplication, instead of rendering spans and messages again. The cache stops
     * growing at {@value #MAX_CACHED_DESCRIPTIONS} entries and formats further diagnostics directly.
     *
     * @param diagnostic the retained diagnostic
     * @return the diagnostic's compact description
     */
    @NotNull
    static String compact(@NotNull final Diagnostic diagnostic) {
        final String cached = DESCRIPTIONS.get(diagnostic);
        if (cached != null) {
            return cached;
        }
        final String described = describe(diagnostic);
        if (DESCRIPTIONS.size() < MAX_CACHED_DESCRIPTIONS) {
            DESCRIPTIONS.putIfAbsent(diagnostic, described);
        }
        return described;
    }

    /**
     * Formats one diagnostic as its code, anchor span, rendered primary message, and secondary labels.
     *
     * @param diagnostic the retained diagnostic
     * @return the freshly formatted compact description
     * @throws NullPointerException if the diagnostic has no code or no anchor
     */
    @NotNull
    static String describe(@NotNull final Diagnostic diagnostic) {
        final DiagnosticCode code = Objects.requireNonNull(diagnostic.code(), "script diagnostic code");
        final Label anchor = Objects.requireNonNull(diagnostic.anchor(), "script diagnostic anchor");
        final StringBuilder text = new StringBuilder(code.id())
                .append('@')
                .append(anchor.span())
                .append(' ')
                .append(diagnostic.message().toPlainString());
        for (final Label label : diagnostic.labels()) {
            if (!label.isPrimary()) {
                text.append(" [secondary ").append(label.span());
                if (label.message() != null) {
                    text.append(' ').append(label.message().toPlainString());
                }
                text.append(']');
            }
        }
        return text.toString();
    }
}
