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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative forced-break propagation through every document container.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BreakPropagationTest {

    @Test
    @DisplayName("hard literal and explicit break markers force their enclosing groups")
    void forcedLeavesBreakGroups() {
        final Doc.Group hard = group(Docs.hardLine());
        final Doc.Group literal = group(Docs.literalLine());
        final Doc.Group marker = group(Docs.breakParent());
        final BreakPropagation propagation = compute(Docs.concat(hard, literal, marker));

        assertAll(
                () -> assertThat(propagation.breaks(hard)).isTrue(),
                () -> assertThat(propagation.breaks(literal)).isTrue(),
                () -> assertThat(propagation.breaks(marker)).isTrue());
    }

    @Test
    @DisplayName("propagation traverses both if-break branches suffixes and annotations")
    void propagationTraversesAllContainers() {
        final Doc.Group ifBreak = group(Docs.ifBreak(Docs.breakParent(), Docs.empty()));
        final Doc.Group suffix = group(Docs.lineSuffix(Docs.hardLine()));
        final Doc.Group annotated = group(Docs.annotated("x", Docs.literalLine()));
        final Doc.Group fill = group(Docs.fill(List.of(Docs.text("x"), Docs.breakParent())));
        final BreakPropagation propagation = compute(Docs.concat(ifBreak, suffix, annotated, fill));

        assertAll(
                () -> assertThat(propagation.breaks(ifBreak)).isTrue(),
                () -> assertThat(propagation.breaks(suffix)).isTrue(),
                () -> assertThat(propagation.breaks(annotated)).isTrue(),
                () -> assertThat(propagation.breaks(fill)).isTrue());
    }

    @Test
    @DisplayName("a breaking nested group forces every enclosing group")
    void nestedBreakingGroupForcesParent() {
        final Doc.Group inner = new Doc.Group(Docs.text("x"), true, null);
        final Doc.Group outer = group(inner);
        final BreakPropagation propagation = compute(outer);

        assertAll(
                () -> assertThat(propagation.breaks(inner)).isTrue(),
                () -> assertThat(propagation.breaks(outer)).isTrue());
    }

    @Test
    @DisplayName("forced leaves outside a group do not affect a later group")
    void forcedLeafOutsideGroupDoesNotLeak() {
        final Doc.Group group = group(Docs.text("x"));
        final BreakPropagation propagation = compute(Docs.concat(Docs.hardLine(), group));
        assertThat(propagation.breaks(group)).isFalse();
    }

    @Test
    @DisplayName("a shared group is memoized and propagates at each occurrence")
    void sharedGroupIsMemoized() {
        final Doc.Group shared = group(Docs.breakParent());
        final CancellationCadence singleCadence = new CancellationCadence(Cancellation.NONE);
        BreakPropagation.compute(group(Docs.concat(shared)), singleCadence);
        final CancellationCadence repeatedCadence = new CancellationCadence(Cancellation.NONE);
        final Doc.Group outer = group(Docs.concat(shared, shared));
        final BreakPropagation propagation = BreakPropagation.compute(outer, repeatedCadence);

        assertAll(
                () -> assertThat(propagation.breaks(shared)).isTrue(),
                () -> assertThat(propagation.breaks(outer)).isTrue(),
                () -> assertThat(repeatedCadence.steps()).isEqualTo(singleCadence.steps() + 1L));
    }

    @Test
    @DisplayName("querying an unreached group reports an internal contract failure")
    void unreachedGroupFails() {
        final BreakPropagation propagation = compute(Docs.text("x"));
        final Doc.Group unreached = group(Docs.text("y"));
        assertThatIllegalStateException()
                .isThrownBy(() -> propagation.breaks(unreached))
                .withMessage("group was not reached during break propagation");
    }

    @Test
    @DisplayName("one hundred thousand nested groups propagate on a small thread stack")
    void deepGroupsAreIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                Doc doc = Docs.hardLine();
                Doc.Group outer = null;
                for (int depth = 0; depth < 100_000; depth++) {
                    outer = group(doc);
                    doc = outer;
                }
                final BreakPropagation propagation = compute(doc);
                assertThat(propagation.breaks(outer)).isTrue();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-break-propagation", 256L * 1_024L);

        thread.start();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).as("propagation thread finished").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    /**
     * Wraps one document in an optional group.
     *
     * @param contents the group contents
     * @return a new optional group
     */
    @NotNull
    private static Doc.Group group(@NotNull final Doc contents) {
        return new Doc.Group(contents, false, null);
    }

    /**
     * Computes propagation with a non-cancelling cadence.
     *
     * @param root the root document
     * @return the completed table
     */
    @NotNull
    private static BreakPropagation compute(@NotNull final Doc root) {
        return BreakPropagation.compute(root, new CancellationCadence(Cancellation.NONE));
    }
}
