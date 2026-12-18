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

package de.splatgames.aether.nodes.kit.lines.shape;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies section-syntax defaults, validation, snapshots and stable representations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionSyntaxTest {

    @Test
    @DisplayName("brackets and a default builder expose the documented shared defaults")
    void exposesBracketDefaults() {
        final SectionSyntax shared = SectionSyntax.brackets();
        final SectionSyntax built = SectionSyntax.builder().build();

        assertAll(
                () -> assertThat(SectionSyntax.brackets()).isSameAs(shared),
                () -> assertThat(built).isEqualTo(shared),
                () -> assertThat(shared.open()).isEqualTo("["),
                () -> assertThat(shared.close()).isEqualTo("]"),
                () -> assertThat(shared.hasQualifier()).isFalse(),
                () -> assertThat(shared.trailing()).isSameAs(SectionSyntax.Trailing.COMMENT_ALLOWED),
                () -> assertThat(shared.hashCode()).isEqualTo(345_799_052),
                () -> assertThat(shared.toString()).isEqualTo(
                        "SectionSyntax[open=\"[\", close=\"]\", qualifier=none, trailing=COMMENT_ALLOWED]"));
    }

    @Test
    @DisplayName("qualifier accessors reject a syntax without a qualifier")
    void rejectsAbsentQualifierAccess() {
        final SectionSyntax syntax = SectionSyntax.brackets();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(syntax::qualifierQuote)
                        .withMessage("the section syntax has no quoted qualifier"),
                () -> assertThatIllegalStateException().isThrownBy(syntax::qualifierEscape)
                        .withMessage("the section syntax has no quoted qualifier"));
    }

    @Test
    @DisplayName("delimiter declarations reject empty line-breaking and indented opening tokens")
    void rejectsInvalidDelimiters() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().delimiters("", "]"))
                        .withMessageContaining("opening").withMessageContaining("\"\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().delimiters("[", ""))
                        .withMessageContaining("closing").withMessageContaining("\"\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().delimiters("[\n", "]"))
                        .withMessageContaining("[\\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().delimiters("[", "]\r"))
                        .withMessageContaining("]\\r"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().delimiters(" [", "]"))
                        .withMessageContaining("\" [\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().delimiters("\t[", "]"))
                        .withMessageContaining("\\t["));
    }

    @Test
    @DisplayName("qualifier characters reject ambiguous whitespace line breaks surrogates and equality")
    void rejectsInvalidQualifierCharacters() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().quotedQualifier('"', '"')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().quotedQualifier(' ', '\\')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().quotedQualifier('"', '\t')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().quotedQualifier('\n', '\\')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().quotedQualifier('"', '\r')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().quotedQualifier('\uD800', '\\')),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SectionSyntax.builder().quotedQualifier('"', '\uDC00')));
    }

    @Test
    @DisplayName("build rejects a qualifier quote at the start of either delimiter")
    void rejectsAmbiguousQualifierAndDelimiters() {
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> SectionSyntax.builder()
                                .delimiters("\"[", "]")
                                .quotedQualifier('"', '\\')
                                .build()),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> SectionSyntax.builder()
                                .delimiters("[", "\"]")
                                .quotedQualifier('"', '\\')
                                .build()));
    }

    @Test
    @DisplayName("builders are reusable snapshots and toBuilder copies every setting")
    void createsReusableSnapshots() {
        final SectionSyntax.Builder builder = SectionSyntax.builder()
                .delimiters("[[", "]]")
                .quotedQualifier('"', '\\')
                .trailing(SectionSyntax.Trailing.WHITESPACE_ONLY);
        final SectionSyntax first = builder.build();
        final SectionSyntax second = builder.noQualifier().build();
        final SectionSyntax copied = first.toBuilder().build();

        assertAll(
                () -> assertThat(first).isNotSameAs(copied).isEqualTo(copied),
                () -> assertThat(first.hasQualifier()).isTrue(),
                () -> assertThat(first.qualifierQuote()).isEqualTo('"'),
                () -> assertThat(first.qualifierEscape()).isEqualTo('\\'),
                () -> assertThat(first.trailing()).isSameAs(SectionSyntax.Trailing.WHITESPACE_ONLY),
                () -> assertThat(second.hasQualifier()).isFalse(),
                () -> assertThat(first.hashCode()).isEqualTo(-1_136_434_512),
                () -> assertThat(first.toString()).isEqualTo(
                        "SectionSyntax[open=\"[[\", close=\"]]\", qualifier=\"\\\"\" "
                                + "escape=\"\\\\\", trailing=WHITESPACE_ONLY]"));
    }

    @Test
    @DisplayName("reference settings reject null with the public parameter name")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SectionSyntax.builder().delimiters(null, "]"))
                        .withMessage("open"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SectionSyntax.builder().delimiters("[", null))
                        .withMessage("close"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SectionSyntax.builder().trailing(null))
                        .withMessage("policy"));
    }

    @Test
    @DisplayName("different delimiter snapshots retain distinct structural hashes")
    void distributesHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(SectionSyntax.builder().delimiters("[" + index, "]").build().hashCode());
        }

        assertThat(hashes).hasSize(1_000);
    }
}
