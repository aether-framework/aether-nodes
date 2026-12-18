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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies reserved scratch identity, spelling access, sealing and limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScratchBufferTest {

    @Test
    @DisplayName("sealing preserves the reserved id and every appended span")
    void sealsAtReservedIdentity() {
        final SourceMap map = SourceMap.create();
        final ScratchBuffer scratch = map.openScratch("pasted", null);
        final SourceId reserved = scratch.unit();
        final Span first = scratch.append("ab");
        final Span empty = scratch.append("");
        final Span second = scratch.append("cd");

        assertAll(
                () -> assertThat(map.size()).isOne(),
                () -> assertThat(map.findUnit(reserved)).isNull(),
                () -> assertThat(scratch.text(first)).isEqualTo("ab"),
                () -> assertThat(empty).isEqualTo(Span.empty(reserved, 2)),
                () -> assertThat(scratch.text(second)).isEqualTo("cd"),
                () -> assertThat(scratch.toString()).isEqualTo("ScratchBuffer[#0, 4 chars, open]"));

        final SourceUnit sealed = scratch.seal();

        assertAll(
                () -> assertThat(sealed.id()).isEqualTo(reserved),
                () -> assertThat(scratch.seal()).isSameAs(sealed),
                () -> assertThat(map.text(first)).isEqualTo("ab"),
                () -> assertThat(map.text(second)).isEqualTo("cd"),
                () -> assertThat(scratch.isSealed()).isTrue(),
                () -> assertThat(scratch.toString()).isEqualTo("ScratchBuffer[#0, 4 chars, sealed]"),
                () -> assertThatThrownBy(() -> scratch.append("x"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("scratch buffer is sealed"));
        scratch.close();
    }

    @Test
    @DisplayName("equal scratch buffers never intern or supersede one another")
    void neverInternsEqualBuffers() {
        final SourceMap map = SourceMap.create();
        final ScratchBuffer first = map.openScratch("same", null);
        final ScratchBuffer second = map.openScratch("same", null);
        first.append("text");
        second.append("text");

        final SourceUnit firstUnit = first.seal();
        final SourceUnit secondUnit = second.seal();

        assertAll(
                () -> assertThat(firstUnit).isNotSameAs(secondUnit),
                () -> assertThat(firstUnit.id()).isNotEqualTo(secondUnit.id()),
                () -> assertThat(map.isSuperseded(firstUnit.id())).isFalse(),
                () -> assertThat(map.isSuperseded(secondUnit.id())).isFalse(),
                () -> assertThat(map.units()).containsExactly(firstUnit, secondUnit));
    }

    @Test
    @DisplayName("close seals an open buffer and stays idempotent")
    void closeSealsExactlyOnce() {
        final SourceMap map = SourceMap.create();
        final ScratchBuffer scratch = map.openScratch("temporary", null);
        scratch.append("x");

        scratch.close();
        final SourceUnit unit = map.unit(scratch.unit());
        scratch.close();

        assertAll(
                () -> assertThat(scratch.isSealed()).isTrue(),
                () -> assertThat(scratch.seal()).isSameAs(unit),
                () -> assertThat(unit.text().asString()).isEqualTo("x"));
    }

    @Test
    @DisplayName("text validates null unit identity and current bounds before and after sealing")
    void validatesTextSpans() {
        final SourceMap map = SourceMap.create();
        final ScratchBuffer scratch = map.openScratch("temporary", null);
        scratch.append("abc");
        final SourceId other = SourceId.of(scratch.unit().index() + 1);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> scratch.text(null))
                        .withMessage("span"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> scratch.text(Span.empty(other, 0)))
                        .withMessageContaining("does not belong"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> scratch.text(Span.of(scratch.unit(), 0, 4))));

        scratch.seal();
        assertThat(scratch.text(Span.of(scratch.unit(), 1, 3))).isEqualTo("bc");
    }

    @Test
    @DisplayName("append over the unit limit leaves the buffer unchanged")
    void enforcesUnitLengthBeforeMutation() {
        final SourceLimits limits = SourceLimits.defaults().withMaxUnitLength(2);
        final SourceMap map = SourceMap.create(limits);
        final ScratchBuffer scratch = map.openScratch("limited", null);
        scratch.append("ab");

        assertThatThrownBy(() -> scratch.append("c"))
                .isInstanceOfSatisfying(SourceLimitException.class, exception -> assertAll(
                        () -> assertThat(exception.limit()).isEqualTo(SourceLimit.UNIT_LENGTH),
                        () -> assertThat(exception.maximum()).isEqualTo(2),
                        () -> assertThat(exception.actual()).isEqualTo(3)));
        assertThat(scratch.length()).isEqualTo(2);
    }

    @Test
    @DisplayName("allocated-id and live-unit limits are checked at reservation and sealing")
    void checksReservationAndSealingLimits() {
        final SourceMap allocatedMap = SourceMap.create(
                SourceLimits.defaults().withMaxAllocatedIds(1));
        final ScratchBuffer reserved = allocatedMap.openScratch("first", null);

        assertThatThrownBy(() -> allocatedMap.openScratch("second", null))
                .isInstanceOfSatisfying(SourceLimitException.class,
                        exception -> assertThat(exception.limit()).isEqualTo(SourceLimit.ALLOCATED_IDS));

        final SourceMap liveMap = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
        liveMap.addRoot(SourceText.of("root", "x"));
        final ScratchBuffer blocked = liveMap.openScratch("blocked", null);
        blocked.append("y");

        assertThatThrownBy(blocked::seal)
                .isInstanceOfSatisfying(SourceLimitException.class,
                        exception -> assertThat(exception.limit()).isEqualTo(SourceLimit.UNITS));
        assertAll(
                () -> assertThat(blocked.isSealed()).isFalse(),
                () -> assertThat(liveMap.units()).hasSize(1),
                () -> assertThat(liveMap.size()).isEqualTo(2),
                () -> assertThat(allocatedMap.units()).isEmpty(),
                () -> assertThat(reserved.isSealed()).isFalse());
    }

    @Test
    @DisplayName("a failed seal remains retryable after live capacity is released")
    void retriesFailedSeal() {
        final SourceMap map = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
        map.addRoot(SourceText.of("drop", "x"));
        final ScratchBuffer scratch = map.openScratch("retry", null);
        scratch.append("y");

        assertThatThrownBy(scratch::seal)
                .isInstanceOfSatisfying(SourceLimitException.class,
                        exception -> assertThat(exception.limit()).isEqualTo(SourceLimit.UNITS));
        assertThat(scratch.isSealed()).isFalse();

        map.sweep((final SourceUnit ignored) -> false);
        final SourceUnit sealed = scratch.seal();
        assertAll(
                () -> assertThat(sealed.id()).isEqualTo(scratch.unit()),
                () -> assertThat(sealed.text().asString()).isEqualTo("y"));
    }

    @Test
    @DisplayName("closing after its cause is swept seals without a stale provenance reference")
    void sealsAfterCauseIsSwept() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final ScratchBuffer scratch = map.openScratch("pasted", root.span());
        scratch.append("joined");

        map.sweep((final SourceUnit ignored) -> false);
        scratch.close();
        final SourceUnit sealed = map.unit(scratch.unit());

        assertAll(
                () -> assertThat(sealed.text().asString()).isEqualTo("joined"),
                () -> assertThat(sealed.origin()).isEqualTo(new SourceOrigin.Synthetic("pasted", null)),
                () -> assertThat(scratch.isSealed()).isTrue());
    }

    @Test
    @DisplayName("open scratch references remain valid after their own cause is swept")
    void acceptsOpenScratchReferencesAfterTheirCauseIsSwept() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "#include \"included\""));
        final ScratchBuffer scratch = map.openScratch("directive", root.span());
        final Span directive = scratch.append("#include \"included\"");

        map.sweep((final SourceUnit ignored) -> false);
        final SourceUnit synthetic = map.addSynthetic(
                SourceText.of("generated", "text"), "generated", directive);
        final ResourceId resource = ResourceId.virtual("included");
        final SourceUnit included = map.addIncluded(directive, SourceText.of("included", "body"), resource);

        assertAll(
                () -> assertThat(synthetic.origin()).isEqualTo(new SourceOrigin.Synthetic("generated", directive)),
                () -> assertThat(included.origin()).isEqualTo(new SourceOrigin.Included(directive)),
                () -> assertThat(included.includeDepth()).isOne());
    }

    @Test
    @DisplayName("include stacks stop at a pending scratch directive parent")
    void stopsIncludeStackAtUnsealedDirectiveParent() {
        final SourceMap map = SourceMap.create();
        final ScratchBuffer scratch = map.openScratch("directive", null);
        final Span directive = scratch.append("#include \"included\"");
        final ResourceId resource = ResourceId.virtual("included");
        final SourceUnit included = map.addIncluded(directive, SourceText.of("included", "body"), resource);

        assertAll(
                () -> assertThat(included.parent()).isNull(),
                () -> assertThat(map.includeStack(included.id())).containsExactly(
                        new IncludeFrame(included.id(), directive, resource)));

        final SourceUnit sealed = scratch.seal();
        assertThat(included.parent()).isSameAs(sealed);
    }

    @Test
    @DisplayName("an expansion may retain a spelling from an unsealed scratch buffer")
    void supportsExpansionBeforeSealing() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "call"));
        final ScratchBuffer scratch = map.openScratch("spelling", root.span());
        final Span spelling = scratch.append("joined");

        final SourceUnit expanded = map.beginExpansion(root.span(), "JOIN", ExpansionKind.FUNCTION_MACRO)
                .layout(ExpansionLayout.VIRTUAL)
                .appendSpelled(spelling)
                .finish();
        final int removed = map.sweep((final SourceUnit ignored) -> true);

        assertAll(
                () -> assertThat(removed).isZero(),
                () -> assertThat(expanded.text().asString()).isEqualTo("joined"),
                () -> assertThat(expanded.segments().origin(0)).isEqualTo(spelling));
        scratch.seal();
        assertThat(map.text(spelling)).isEqualTo("joined");
    }
}
