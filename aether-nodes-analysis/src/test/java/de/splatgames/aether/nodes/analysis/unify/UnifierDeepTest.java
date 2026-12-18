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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.analysis.unify.TestTypes.INT;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.list;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.pair;
import static de.splatgames.aether.nodes.analysis.unify.TestTypes.var;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Verifies iterative depth handling and memoised expansion of shared bindings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnifierDeepTest {

    /**
     * Depth that is far beyond a 256 KiB recursive Java stack.
     */
    private static final int DEEP_TERM_DEPTH = 100_000;

    /**
     * Bounded wait that turns a lost termination guarantee into a named test failure.
     */
    private static final Duration JOIN_TIMEOUT = Duration.ofSeconds(10);

    @Test
    @DisplayName("resolve shares a forty-level exponentially expanding binding DAG")
    void resolveSharesRepeatedBindingsLinearly() {
        final UnificationTable<TestTypes.Term> table = UnificationTable.create();
        final InferenceVar[] variables = new InferenceVar[41];
        for (int index = 0; index < variables.length; index++) {
            variables[index] = table.newVar(0);
        }
        final TestTypes.TermStructure structure = new TestTypes.TermStructure();
        final Unifier<TestTypes.Term> unifier = Unifier.of(table, structure);
        for (int index = 0; index < 40; index++) {
            final TestTypes.Term duplicated = pair(var(variables[index + 1]), var(variables[index + 1]));
            assertThat(unifier.unify(var(variables[index]), duplicated).isUnified()).isTrue();
        }

        final TestTypes.Term resolved = unifier.resolve(var(variables[0]));
        TestTypes.Term current = resolved;
        for (int index = 0; index < 39; index++) {
            assertThat(current.args()).hasSize(2);
            assertThat(current.args().get(0)).isSameAs(current.args().get(1));
            current = current.args().get(0);
        }
        assertThat(current.args()).hasSize(2);
        assertThat(current.args().get(0)).isEqualTo(current.args().get(1));
        current = current.args().get(0);

        final TestTypes.Term leaf = current;
        final TestTypes.Term resolvedAgain = unifier.resolve(resolved);
        final List<InferenceVar> generalizable = unifier.generalizable(resolved, 0);
        final InferenceVar fresh = table.newVar(0);
        final UnifyResult<TestTypes.Term> freshResult = unifier.unify(var(fresh), resolved);
        final UnifyResult<TestTypes.Term> originalResult = unifier.unify(var(variables[0]), resolved);

        assertAll(
                () -> assertThat(leaf).isEqualTo(var(variables[40])),
                () -> assertThat(resolvedAgain).isSameAs(resolved),
                () -> assertThat(unifier.occurs(variables[40], resolved)).isTrue(),
                () -> assertThat(generalizable).isEmpty(),
                () -> assertThat(freshResult.isUnified()).isTrue(),
                () -> assertThat(originalResult.isUnified()).isTrue(),
                () -> assertThat(structure.withChildrenCalls()).isEqualTo(39));
    }

    @Test
    @DisplayName("unify and resolve one hundred thousand levels on a 256 KiB stack")
    void handlesDeepTermsIteratively() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<Boolean> unified = new AtomicReference<>();
        final AtomicReference<Boolean> sameResolvedRoot = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final TestTypes.Term left = chain(DEEP_TERM_DEPTH);
                final TestTypes.Term right = chain(DEEP_TERM_DEPTH);
                final Unifier<TestTypes.Term> unifier = Unifier.of(
                        UnificationTable.create(), new TestTypes.TermStructure());
                unified.set(unifier.unify(left, right).isUnified());
                sameResolvedRoot.set(unifier.resolve(left) == left);
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-unifier-test", 256 * 1024);

        thread.start();
        final boolean terminated = thread.join(JOIN_TIMEOUT);

        assertThat(terminated).as("deep unifier thread terminated within %s", JOIN_TIMEOUT).isTrue();
        if (failure.get() != null) {
            fail("deep unifier thread failed", failure.get());
        }
        assertAll(
                () -> assertThat(unified.get()).isTrue(),
                () -> assertThat(sameResolvedRoot.get()).isTrue());
    }

    /**
     * Builds a unary term iteratively.
     *
     * @param depth the number of list constructors
     * @return the deep term rooted above {@link TestTypes#INT}
     */
    @NotNull
    private static TestTypes.Term chain(final int depth) {
        TestTypes.Term term = INT;
        for (int index = 0; index < depth; index++) {
            term = list(term);
        }
        return term;
    }
}
