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

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies shadow-stack depth, location tracking, bounded traces and maximum-depth statistics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutionContextCallsTest {

    @Test
    @DisplayName("the rejected fourth call retains three active calls and captures four ordered frames")
    void rejectsCallBeyondDepthLimit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest", "abcdef"));
        final Span first = unit.span(0, 1);
        final Span second = unit.span(1, 2);
        final Span third = unit.span(2, 3);
        final Span rejected = unit.span(3, 4);
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(3))
                .build();
        context.enterCall(new GuestCallSite("callee1", first));
        context.enterCall(new GuestCallSite("callee2", second));
        context.enterCall(new GuestCallSite("callee3", third));
        final CallDepthExceeded abort = assertThrows(
                CallDepthExceeded.class,
                () -> context.enterCall(new GuestCallSite("callee4", rejected)));

        assertAll(
                () -> assertThat(abort.limit()).isEqualTo(3),
                () -> assertThat(abort.depth()).isEqualTo(3),
                () -> assertThat(abort.nativeStack()).isFalse(),
                () -> assertThat(context.depth()).isEqualTo(3),
                () -> assertThat(abort.guestStackTrace().frames()).containsExactly(
                        new GuestFrame("callee3", rejected),
                        new GuestFrame("callee2", third),
                        new GuestFrame("callee1", second),
                        new GuestFrame("<main>", first)));
    }

    @Test
    @DisplayName("stack growth reaches a non-power-of-two maximum and captures the root frame")
    void growsToConfiguredMaximum() {
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(1_000))
                .build();
        final GuestCallSite site = new GuestCallSite("f", null);
        for (int index = 0; index < 1_000; index++) {
            context.enterCall(site);
        }
        final CallDepthExceeded abort = assertThrows(CallDepthExceeded.class, () -> context.enterCall(site));
        assertAll(
                () -> assertThat(context.depth()).isEqualTo(1_000),
                () -> assertThat(abort.guestStackTrace().frames()).hasSize(1_001),
                () -> assertThat(abort.guestStackTrace().elidedFrames()).isZero());
    }

    @Test
    @DisplayName("exit and unwind validate depth and restore the caller call-site location")
    void exitsAndUnwinds() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest", "abcdef"));
        final Span first = unit.span(0, 1);
        final Span second = unit.span(1, 2);
        final Span third = unit.span(2, 3);
        final ExecutionContext context = ExecutionContext.create();

        assertThatIllegalStateException().isThrownBy(context::exitCall).withMessage("no guest call is active");
        context.enterCall(new GuestCallSite("a", first));
        context.enterCall(new GuestCallSite("b", second));
        final int mark = context.depthMark();
        context.enterCall(new GuestCallSite("c", third));
        context.enterCall(new GuestCallSite("d", null));
        context.unwindTo(mark);

        assertAll(
                () -> assertThat(context.depth()).isEqualTo(2),
                () -> assertThat(context.currentLocation()).isEqualTo(third),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> context.unwindTo(-1))
                        .withMessage("mark must be in [0, depth]: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> context.unwindTo(3))
                        .withMessage("mark must be in [0, depth]: 3 > 2"));
        context.unwindTo(mark);
        assertThat(context.currentLocation()).isEqualTo(third);
        context.exitCall();
        assertThat(context.currentLocation()).isEqualTo(second);
    }

    @Test
    @DisplayName("statement, enter and exit transitions track the innermost location")
    void tracksCurrentLocation() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest", "abc"));
        final Span statement = unit.span(0, 1);
        final Span siteSpan = unit.span(1, 2);
        final Span calleeStatement = unit.span(2, 3);
        final ExecutionContext context = ExecutionContext.create();

        assertThat(context.currentLocation()).isNull();
        context.statement(statement);
        assertThat(context.currentLocation()).isEqualTo(statement);
        context.enterCall(new GuestCallSite("f", siteSpan));
        assertThat(context.currentLocation()).isNull();
        context.statement(calleeStatement);
        assertThat(context.currentLocation()).isEqualTo(calleeStatement);
        context.exitCall();
        assertThat(context.currentLocation()).isEqualTo(siteSpan);
        context.enterCall(new GuestCallSite("g", null));
        context.exitCall();
        assertThat(context.currentLocation()).isNull();
    }

    @Test
    @DisplayName("deep traces retain the literal inner and outer frame boundaries")
    void elidesMiddleOfDeepTrace() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest", "x".repeat(5_001)));
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(10_000))
                .build();
        for (int index = 0; index < 5_000; index++) {
            context.enterCall(new GuestCallSite("f" + index, unit.span(index, index + 1)));
        }
        final Span current = unit.span(5_000, 5_001);
        context.statement(current);
        final GuestStackTrace trace = context.captureStackTrace();

        assertAll(
                () -> assertThat(trace.frames()).hasSize(1_024),
                () -> assertThat(trace.elidedFrames()).isEqualTo(3_977),
                () -> assertThat(trace.frames().get(0)).isEqualTo(new GuestFrame("f4999", current)),
                () -> assertThat(trace.frames().get(511).functionName()).isEqualTo("f4488"),
                () -> assertThat(trace.frames().get(512).functionName()).isEqualTo("f510"),
                () -> assertThat(trace.frames().get(1_022)).isEqualTo(
                        new GuestFrame("f0", unit.span(1, 2))),
                () -> assertThat(trace.frames().get(1_023)).isEqualTo(
                        new GuestFrame("<main>", unit.span(0, 1))));
    }

    @Test
    @DisplayName("trace retention changes from complete to one elided frame at the exact boundary")
    void handlesTraceBoundary() {
        final GuestCallSite site = new GuestCallSite("f", null);
        final ExecutionContext complete = ExecutionContext.create();
        for (int index = 0; index < 1_023; index++) {
            complete.enterCall(site);
        }
        final ExecutionContext elided = ExecutionContext.create();
        for (int index = 0; index < 1_024; index++) {
            elided.enterCall(site);
        }
        assertAll(
                () -> assertThat(complete.captureStackTrace().frames()).hasSize(1_024),
                () -> assertThat(complete.captureStackTrace().elidedFrames()).isZero(),
                () -> assertThat(elided.captureStackTrace().frames()).hasSize(1_024),
                () -> assertThat(elided.captureStackTrace().elidedFrames()).isOne());
    }

    @Test
    @DisplayName("statistics retain the deepest reached stack after unwind")
    void tracksMaximumDepth() {
        final long[] now = {100L};
        final ExecutionContext context = ExecutionContext.builder().clock(() -> now[0]).build();
        final GuestCallSite site = new GuestCallSite("f", null);
        for (int index = 0; index < 7; index++) {
            context.enterCall(site);
        }
        context.unwindTo(2);
        context.step(3L);
        context.allocate(4L);
        context.output(5L);
        now[0] = 109L;
        final EvaluationStats stats = context.stats();

        assertAll(
                () -> assertThat(stats.maxDepth()).isEqualTo(7),
                () -> assertThat(stats.steps()).isEqualTo(3L),
                () -> assertThat(stats.allocationUnits()).isEqualTo(4L),
                () -> assertThat(stats.outputChars()).isEqualTo(5L),
                () -> assertThat(stats.elapsed()).isEqualTo(java.time.Duration.ofNanos(9L)));
    }

    @Test
    @DisplayName("enterCall rejects a null site before examining context state")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullSite() {
        assertThatNullPointerException()
                .isThrownBy(() -> ExecutionContext.create().enterCall(null))
                .withMessage("site");
    }

    @Test
    @DisplayName("call-site records with equal names and different spans retain hash spread")
    void spreadsCallSiteHashes() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest", "x".repeat(101)));
        final List<Integer> hashes = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            hashes.add(new GuestCallSite("f", unit.span(index, index + 1)).hashCode());
        }
        assertThat(hashes).doesNotHaveDuplicates();
    }
}
