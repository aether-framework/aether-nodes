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

package de.splatgames.aether.nodes.benchmarks.tree;

import de.splatgames.aether.nodes.benchmarks.inputs.ConfigKind;
import de.splatgames.aether.nodes.benchmarks.inputs.ConfigSyntax;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.tree.Attribute;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Measures identity-keyed, value-keyed and circular memoized attributes over 10,000 nodes.
 *
 * <p>Two equal but distinct red-cursor arrays distinguish identity from value memoization. Cold synthesized methods
 * reset their attributes; warm methods read prefilled memos. The circular graph is 100 rings of 100 nodes, bounding
 * recursive dependency depth while still evaluating 10,000 keys to a fixpoint. Mutable attributes are confined to one
 * JMH thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(2)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class AttributeBenchmark {

    /**
     * Number of syntax cursors and circular keys visited per invocation.
     */
    private static final int NODES = 10_000;

    /**
     * Number of keys in each circular dependency ring.
     */
    private static final int RING = 100;

    /**
     * First cursor materialization used for cold and identity-warm reads.
     */
    @NotNull
    private SyntaxNode[] first = new SyntaxNode[0];

    /**
     * Equal, distinct cursor materialization used for value-warm reads.
     */
    @NotNull
    private SyntaxNode[] second = new SyntaxNode[0];

    /**
     * Identity-keyed attribute reset by the cold measurement.
     */
    @NotNull
    private Attribute<SyntaxNode, Integer> identityColdAttribute =
            Attribute.of("identity cold", node -> node.fullRange().start());

    /**
     * Identity-keyed attribute prefilled for the warm measurement.
     */
    @NotNull
    private Attribute<SyntaxNode, Integer> identityWarmAttribute =
            Attribute.of("identity warm", node -> node.fullRange().start());

    /**
     * Value-keyed attribute reset by the cold measurement.
     */
    @NotNull
    private Attribute<SyntaxNode, Integer> valueColdAttribute =
            Attribute.byValue("value cold", node -> node.fullRange().start());

    /**
     * Value-keyed attribute prefilled using the first cursor array.
     */
    @NotNull
    private Attribute<SyntaxNode, Integer> valueWarmAttribute =
            Attribute.byValue("value warm", node -> node.fullRange().start());

    /**
     * Stable boxed identities used as circular attribute keys.
     */
    @NotNull
    private Integer[] keys = new Integer[0];

    /**
     * Next-key index for every circular attribute key.
     */
    @NotNull
    private int[] next = new int[0];

    /**
     * Circular maximum attribute reset by every measured invocation.
     */
    @NotNull
    private Attribute<Integer, Integer> circularAttribute =
            Attribute.circular("maximum", 0, (self, node) -> node % 977);

    /**
     * Creates state for the JMH harness.
     */
    public AttributeBenchmark() {
        // JMH creates benchmark state through the public no-argument constructor.
    }

    /**
     * Builds cursor arrays, memoized attributes and circular dependency rings once per trial.
     */
    @Setup(Level.Trial)
    public void setUp() {
        final List<GreenElement> children = new ArrayList<>(NODES);
        for (int index = 0; index < NODES; index++) {
            final GreenToken token = GreenToken.of(
                    ConfigSyntax.kind(ConfigKind.IDENT), "k" + index % 10);
            children.add(GreenNode.of(ConfigSyntax.kind(ConfigKind.ENTRY), List.of(token)));
        }
        final GreenNode file = GreenNode.of(ConfigSyntax.kind(ConfigKind.FILE), children);
        final SyntaxNode root = SyntaxTree.detached(file).root();
        this.first = root.children().toArray(SyntaxNode[]::new);
        this.second = root.children().toArray(SyntaxNode[]::new);
        this.identityColdAttribute = Attribute.of("identity cold", node -> node.fullRange().start());
        this.identityWarmAttribute = Attribute.of("identity warm", node -> node.fullRange().start());
        this.valueColdAttribute = Attribute.byValue("value cold", node -> node.fullRange().start());
        this.valueWarmAttribute = Attribute.byValue("value warm", node -> node.fullRange().start());
        for (final SyntaxNode node : this.first) {
            this.identityWarmAttribute.get(node);
            this.valueWarmAttribute.get(node);
        }
        this.keys = new Integer[NODES];
        this.next = new int[NODES];
        for (int index = 0; index < NODES; index++) {
            this.keys[index] = Integer.valueOf(index);
            this.next[index] = index / RING * RING + (index % RING + 1) % RING;
        }
        this.circularAttribute = Attribute.circular("maximum", 0,
                (self, node) -> Math.max(node % 977, self.get(this.keys[this.next[node]])));
    }

    /**
     * Resets and fills the identity-keyed memo over the first cursor array.
     *
     * @return the sum of computed full-range starts
     */
    @Benchmark
    @OperationsPerInvocation(NODES)
    public long identityCold() {
        this.identityColdAttribute.reset();
        return sum(this.identityColdAttribute, this.first);
    }

    /**
     * Reads identity memo hits over the cursor array used to prefill it.
     *
     * @return the sum of cached full-range starts
     */
    @Benchmark
    @OperationsPerInvocation(NODES)
    public long identityWarm() {
        return sum(this.identityWarmAttribute, this.first);
    }

    /**
     * Resets and fills the value-keyed memo over the first cursor array.
     *
     * @return the sum of computed full-range starts
     */
    @Benchmark
    @OperationsPerInvocation(NODES)
    public long byValueCold() {
        this.valueColdAttribute.reset();
        return sum(this.valueColdAttribute, this.first);
    }

    /**
     * Reads value memo hits through equal cursors from a second materialization.
     *
     * @return the sum of cached full-range starts
     */
    @Benchmark
    @OperationsPerInvocation(NODES)
    public long byValueWarm() {
        return sum(this.valueWarmAttribute, this.second);
    }

    /**
     * Resets and evaluates the circular maximum attribute over all rings.
     *
     * @return the sum of converged ring values
     */
    @Benchmark
    @OperationsPerInvocation(NODES)
    public long circular() {
        this.circularAttribute.reset();
        long sum = 0L;
        for (final Integer key : this.keys) {
            sum += this.circularAttribute.get(key);
        }
        return sum;
    }

    /**
     * Returns one cursor from the array that primes identity-keyed warm reads.
     *
     * @return the first cursor materialization's initial cursor
     */
    @NotNull
    @Contract(pure = true)
    SyntaxNode firstCursor() {
        return this.first[0];
    }

    /**
     * Returns the equal but distinct cursor paired with {@link #firstCursor()}.
     *
     * @return the second cursor materialization's initial cursor
     */
    @NotNull
    @Contract(pure = true)
    SyntaxNode secondCursor() {
        return this.second[0];
    }

    /**
     * Returns the identity-keyed attribute prefilled for warm reads.
     *
     * @return the mutable identity-keyed warm attribute
     */
    @NotNull
    @Contract(pure = true)
    Attribute<SyntaxNode, Integer> identityWarmAttribute() {
        return this.identityWarmAttribute;
    }

    /**
     * Returns the value-keyed attribute prefilled for warm reads.
     *
     * @return the mutable value-keyed warm attribute
     */
    @NotNull
    @Contract(pure = true)
    Attribute<SyntaxNode, Integer> valueWarmAttribute() {
        return this.valueWarmAttribute;
    }

    /**
     * Sums one syntax-node attribute over a cursor array.
     *
     * @param attribute the memoized attribute to read
     * @param nodes the cursors visited in array order
     * @return the sum of attribute values
     */
    private static long sum(@NotNull final Attribute<SyntaxNode, Integer> attribute,
                            @NotNull final SyntaxNode[] nodes) {
        long sum = 0L;
        for (final SyntaxNode node : nodes) {
            sum += attribute.get(node);
        }
        return sum;
    }
}
