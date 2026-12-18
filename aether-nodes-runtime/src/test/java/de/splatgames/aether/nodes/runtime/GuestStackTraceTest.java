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

import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded guest-trace storage, conversion and structural value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestStackTraceTest {

    @Test
    @DisplayName("the empty trace is shared and contains no frames or elision")
    void sharesEmptyTrace() {
        assertAll(
                () -> assertThat(GuestStackTrace.empty()).isSameAs(GuestStackTrace.empty()),
                () -> assertThat(GuestStackTrace.empty().frames()).isEmpty(),
                () -> assertThat(GuestStackTrace.empty().elidedFrames()).isZero(),
                () -> assertThat(GuestStackTrace.empty().toTraceFrames()).isEmpty(),
                () -> assertThat(GuestStackTrace.empty().toString()).isEqualTo("GuestStackTrace[]"));
    }

    @Test
    @DisplayName("diagnostic frames preserve order, code-rendered names and locations")
    void convertsFrames() {
        final GuestStackTrace trace = GuestStackTrace.of(List.of(
                new GuestFrame("f", null), new GuestFrame("<main>", null)), 0);
        final List<TraceFrame> converted = trace.toTraceFrames();

        assertAll(
                () -> assertThat(converted).hasSize(2),
                () -> assertThat(converted.get(0).description().toPlainString()).isEqualTo("`f`"),
                () -> assertThat(converted.get(0).span()).isNull(),
                () -> assertThat(converted.get(1).description().toPlainString()).isEqualTo("`<main>`"));
    }

    @Test
    @DisplayName("string formatting shows at most sixteen entries")
    void boundsStringFormatting() {
        final List<GuestFrame> frames = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            frames.add(new GuestFrame("f" + index, null));
        }
        final GuestStackTrace trace = GuestStackTrace.of(frames, 0);
        assertThat(trace.toString()).isEqualTo(
                "GuestStackTrace[f0, f1, f2, f3, f4, f5, f6, f7, f8, f9, f10, f11, f12, f13, f14, f15, ... 4 more]");
    }

    @Test
    @DisplayName("trace construction enforces null, retention and elision invariants")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesInvariants() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GuestStackTrace.of(null, 0))
                        .withMessage("frames"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GuestStackTrace.of(Arrays.asList((GuestFrame) null), 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GuestStackTrace.of(List.of(new GuestFrame("f", null)), 1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> GuestStackTrace.of(List.of(), -1)));
    }

    @Test
    @DisplayName("frame and elision values determine equality and spread hashes")
    void hasStructuralValueSemantics() {
        final List<GuestFrame> frames = new ArrayList<>();
        for (int index = 0; index < GuestStackTrace.MAX_FRAMES; index++) {
            frames.add(new GuestFrame("f", null));
        }
        final GuestStackTrace first = GuestStackTrace.of(frames, 1);
        final GuestStackTrace equal = GuestStackTrace.of(frames, 1);
        final List<Integer> hashes = new ArrayList<>();
        for (int elided = 1; elided <= 100; elided++) {
            hashes.add(GuestStackTrace.of(frames, elided).hashCode());
        }

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(hashes).doesNotHaveDuplicates());
    }

    @Test
    @DisplayName("trace-frame conversion allocates a distinct unmodifiable list for an empty trace")
    void allocatesDistinctConvertedListsForEmptyTrace() {
        final List<TraceFrame> first = GuestStackTrace.empty().toTraceFrames();
        final List<TraceFrame> second = GuestStackTrace.empty().toTraceFrames();

        assertThat(first).isNotSameAs(second).isEmpty();
    }

    @Test
    @DisplayName("string formatting includes locations and elided frames in its literal remaining count")
    void formatsLocationsAndElisionCount() {
        final List<GuestFrame> frames = new ArrayList<>();
        for (int index = 0; index < GuestStackTrace.MAX_FRAMES; index++) {
            frames.add(new GuestFrame("f" + index, index == 0 ? new Span(SourceId.of(3), 0, 1) : null));
        }
        final GuestStackTrace trace = GuestStackTrace.of(frames, 4);

        assertThat(trace.toString()).isEqualTo(
                "GuestStackTrace[f0 at #3:0..1, f1, f2, f3, f4, f5, f6, f7, f8, f9, f10, f11, f12, f13, f14, f15, "
                        + "... 1012 more]");
    }

}
