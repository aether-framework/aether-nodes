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

package de.splatgames.aether.nodes.preprocess.ide;

import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies rename-feasibility values, validation, structural equality, and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RenameFeasibilityTest {

    @Test
    @DisplayName("allowed values reject a missing list or element")
    void allowedRejectsNulls() {
        assertAll(
                () -> assertThatThrownBy(() -> new RenameFeasibility.Allowed(null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessageContaining("edits"),
                () -> assertThatThrownBy(() -> new RenameFeasibility.Allowed(List.of(Span.of(0, 0, 1), null)))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("allowed values copy their input and expose an unmodifiable list")
    void allowedCopiesAndProtectsEdits() {
        final ArrayList<Span> input = new ArrayList<>();
        input.add(Span.of(0, 1, 2));
        final RenameFeasibility.Allowed allowed = new RenameFeasibility.Allowed(input);

        input.add(Span.of(0, 2, 3));

        assertAll(
                () -> assertThat(allowed.edits()).containsExactly(Span.of(0, 1, 2)),
                () -> assertThatThrownBy(() -> allowed.edits().add(Span.of(0, 3, 4)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("rejected values require a blocker and reason but allow an absent macro name")
    void rejectedValidatesRequiredComponents() {
        final Span blocker = Span.of(0, 1, 2);

        assertAll(
                () -> assertThatThrownBy(
                        () -> new RenameFeasibility.Rejected(null, "F", RejectReason.SYNTHESIZED))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessageContaining("blocker"),
                () -> assertThatThrownBy(() -> new RenameFeasibility.Rejected(blocker, "F", null))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessageContaining("reason"),
                () -> assertThat(new RenameFeasibility.Rejected(blocker, null, RejectReason.NOT_EDITABLE).macroName())
                        .isNull());
    }

    @Test
    @DisplayName("record rendering remains literal for short values")
    void rendersShortValues() {
        final RenameFeasibility.Allowed allowed = new RenameFeasibility.Allowed(
                List.of(Span.of(0, 1, 2), Span.of(1, 0, 1)));
        final RenameFeasibility.Rejected rejected = new RenameFeasibility.Rejected(
                Span.of(0, 1, 2), "F", RejectReason.SYNTHESIZED);

        assertAll(
                () -> assertThat(allowed).hasToString("Allowed[edits=[#0:1..2, #1:0..1]]"),
                () -> assertThat(rejected)
                        .hasToString("Rejected[blocker=#0:1..2, macroName=F, reason=SYNTHESIZED]"));
    }

    @Test
    @DisplayName("allowed rendering lists sixteen edits and summarizes the remainder")
    void boundsLongAllowedRendering() {
        final ArrayList<Span> edits = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            edits.add(Span.of(0, index, index + 1));
        }

        assertThat(new RenameFeasibility.Allowed(edits)).hasToString(
                "Allowed[edits=[#0:0..1, #0:1..2, #0:2..3, #0:3..4, #0:4..5, #0:5..6, "
                        + "#0:6..7, #0:7..8, #0:8..9, #0:9..10, #0:10..11, #0:11..12, #0:12..13, "
                        + "#0:13..14, #0:14..15, #0:15..16, ... (4 more)]]");
    }

    @Test
    @DisplayName("equal components produce equal values and hash codes")
    void componentsDefineEqualityAndHashing() {
        final RenameFeasibility.Allowed firstAllowed = new RenameFeasibility.Allowed(List.of(Span.of(0, 1, 2)));
        final RenameFeasibility.Allowed secondAllowed = new RenameFeasibility.Allowed(List.of(Span.of(0, 1, 2)));
        final RenameFeasibility.Rejected firstRejected = new RenameFeasibility.Rejected(
                Span.of(0, 1, 2), "F", RejectReason.SYNTHESIZED);
        final RenameFeasibility.Rejected secondRejected = new RenameFeasibility.Rejected(
                Span.of(0, 1, 2), "F", RejectReason.SYNTHESIZED);

        assertAll(
                () -> assertThat(firstAllowed).isEqualTo(secondAllowed),
                () -> assertThat(firstAllowed.hashCode()).isEqualTo(secondAllowed.hashCode()),
                () -> assertThat(firstRejected).isEqualTo(secondRejected),
                () -> assertThat(firstRejected.hashCode()).isEqualTo(secondRejected.hashCode()));
    }

    @Test
    @DisplayName("different blocker and edit spans retain hash distribution")
    void hashesDistinctSpansApart() {
        final Set<Integer> rejectedHashes = new HashSet<>();
        final Set<Integer> allowedHashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            final Span span = Span.of(0, index, index + 1);
            rejectedHashes.add(new RenameFeasibility.Rejected(
                    span, "F", RejectReason.SYNTHESIZED).hashCode());
            allowedHashes.add(new RenameFeasibility.Allowed(List.of(span)).hashCode());
        }

        assertAll(
                () -> assertThat(rejectedHashes).hasSizeGreaterThanOrEqualTo(990),
                () -> assertThat(allowedHashes).hasSizeGreaterThanOrEqualTo(990));
    }
}
