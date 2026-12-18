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

package de.splatgames.aether.nodes.wasm.internal.section;

import de.splatgames.aether.nodes.wasm.internal.body.EncodedBody;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the branch-hint metadata payload independently of module layout.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BranchHintSectionTest {

    @Test
    @DisplayName("encodes two hinted functions in index order")
    void encodesTwoFunctions() {
        final byte[] payload = BranchHintSection.payload(List.of(
                body(0, new EncodedBody.BranchHint(5, true)),
                body(1, new EncodedBody.BranchHint(5, true))));

        assertThat(hex(payload)).isEqualTo("0200010501010101050101");
    }

    @Test
    @DisplayName("returns null when no function has hints")
    void returnsNullWithoutHints() {
        assertAll(
                () -> assertThat(BranchHintSection.payload(List.of())).isNull(),
                () -> assertThat(BranchHintSection.payload(List.of(body(0)))).isNull());
    }

    @Test
    @DisplayName("skips unhinted bodies without changing encoded function indices")
    void skipsBodiesWithoutHints() {
        final byte[] payload = BranchHintSection.payload(List.of(
                body(0),
                body(1, new EncodedBody.BranchHint(3, false)),
                body(2)));

        assertThat(hex(payload)).isEqualTo("010101030100");
    }

    @Test
    @DisplayName("encodes large body offsets as minimal unsigned LEB128")
    void encodesLargeOffsetsAsLeb() {
        final byte[] payload = BranchHintSection.payload(List.of(
                body(0, new EncodedBody.BranchHint(200, true))));

        assertThat(hex(payload)).isEqualTo("010001c8010101");
    }

    @Test
    @DisplayName("rejects bodies whose function indices do not increase")
    void rejectsDecreasingFunctionIndices() {
        assertAll(
                () -> assertThatThrownBy(() -> BranchHintSection.payload(List.of(body(1), body(0))))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("bodies must be in increasing function index order"),
                () -> assertThatThrownBy(() -> BranchHintSection.payload(List.of(body(0), body(0))))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("bodies must be in increasing function index order"));
    }

    @Test
    @DisplayName("copies and exposes an unmodifiable hint list")
    void copiesHints() {
        final List<EncodedBody.BranchHint> hints = new ArrayList<>();
        final EncodedBody.BranchHint hint = new EncodedBody.BranchHint(5, true);
        hints.add(hint);
        final EncodedBody body = new EncodedBody(
                0, "f", new byte[]{0, 0x0B}, List.of(), 0, hints);
        hints.clear();

        assertAll(
                () -> assertThat(body.hints()).containsExactly(hint),
                () -> assertThatThrownBy(
                                () -> body.hints().add(new EncodedBody.BranchHint(7, false)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("rejects null bodies and negative hint offsets")
    @SuppressWarnings("DataFlowIssue")
    void rejectsInvalidInputs() {
        final List<EncodedBody> bodies = new ArrayList<>();
        bodies.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BranchHintSection.payload(null))
                        .withMessage("bodies"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BranchHintSection.payload(bodies))
                        .withMessage("bodies element"),
                () -> assertThatThrownBy(() -> new EncodedBody.BranchHint(-1, true))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("branch-hint body offset must not be negative: -1"));
    }

    /**
     * Creates one minimal encoded body with selected hints.
     *
     * @param functionIndex final module function index
     * @param hints branch hints
     * @return encoded body fixture
     */
    @NotNull
    private static EncodedBody body(final int functionIndex,
            @NotNull final EncodedBody.BranchHint... hints) {
        return new EncodedBody(
                functionIndex, "f", new byte[]{0, 0x0B}, List.of(), 0, List.of(hints));
    }

    /**
     * Renders an optional byte array as lower-case hexadecimal text.
     *
     * @param bytes bytes to render
     * @return hexadecimal text
     */
    @NotNull
    private static String hex(@NotNull final byte @NotNull [] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
