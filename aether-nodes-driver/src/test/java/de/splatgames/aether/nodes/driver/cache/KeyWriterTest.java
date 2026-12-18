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

package de.splatgames.aether.nodes.driver.cache;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the canonical action-key byte format and explanatory descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyWriterTest {

    @Test
    @DisplayName("domain-only keys match the byte-format vectors")
    void hashesDomainVectors() {
        assertAll(
                () -> assertThat(KeyWriter.start("d").finish().digest().toHex())
                        .isEqualTo("18b48a78fec3355fb7c254ccd2f31bf7f281c8ebc7521ffe3dba01eccc7272f6"),
                () -> assertThat(KeyWriter.start("aether-nodes/compile/v1").finish().digest().toHex())
                        .isEqualTo("58a8c6cf0c3c53f84eb431eee84d25c9a1e83d2ed88b191d4daffdfe1b1fad08"));
    }

    @Test
    @DisplayName("text and integer records match the canonical vector")
    void hashesTextAndIntegerVector() {
        assertThat(KeyWriter.start("d").put("a", "b").put("n", 1L).finish().digest().toHex())
                .isEqualTo("137d2b773e629b52a6b3f4bc96fa937460fa29ed715bef367cb368f026757dee");
    }

    @Test
    @DisplayName("length prefixes distinguish concatenation boundaries")
    void distinguishesTextBoundaries() {
        final ActionKey first = KeyWriter.start("d").put("ab", "c").finish();
        final ActionKey second = KeyWriter.start("d").put("a", "bc").finish();
        assertAll(
                () -> assertThat(first.digest().toHex())
                        .isEqualTo("84996090b13e627ce6d14a31489727c5feac69b8f91928609360fca051651e9f"),
                () -> assertThat(second.digest().toHex())
                        .isEqualTo("c4282b25eca0be0650ffcfa2cc721dfa98517188d7625cd6aaf2b41290874724"),
                () -> assertThat(first).isNotEqualTo(second));
    }

    @Test
    @DisplayName("sorted maps and negative integers match the canonical vector")
    void hashesSortedMapVector() {
        final SortedMap<String, String> values = new TreeMap<>();
        values.put("b", "2");
        values.put("a", "1");
        assertThat(KeyWriter.start("d").putSorted("m", values).put("neg", -1L).finish().digest().toHex())
                .isEqualTo("c38b9df54827a441075f9e6226fddd2a21dd02897ae884212e2d7d90c4657b2f");
    }

    @Test
    @DisplayName("digest records match the canonical vector")
    void hashesDigestVector() {
        final Digest value = Digest.of("abc".getBytes(StandardCharsets.UTF_8));
        assertThat(KeyWriter.start("d").put("x", value).finish().digest().toHex())
                .isEqualTo("6759e185b6a9268dc88a1d641b4b2d80a283b14e725139dd25ba1283250a1c22");
    }

    @Test
    @DisplayName("multi-byte varint lengths match the canonical vector")
    void hashesMultiByteLengthVector() {
        assertThat(KeyWriter.start("d").put("n", "x".repeat(200)).finish().digest().toHex())
                .isEqualTo("c7befb67dabc474f46db9721dc8920dc0bcfdfa004e6d11a72964d0d4ea34e18");
    }

    @Test
    @DisplayName("WTF-8 keeps a lone surrogate distinct from a question mark")
    void preservesLoneSurrogates() {
        final String loneSurrogate = "a\uD800";
        final ActionKey surrogate = KeyWriter.start("d").put("s", loneSurrogate).finish();
        final ActionKey question = KeyWriter.start("d").put("s", "a?").finish();
        assertAll(
                () -> assertThat(surrogate.digest().toHex())
                        .isEqualTo("3f41c5ee60d4650dc2e4796d0ef7d6a7f5d13696e6185f9962c63380ee68f584"),
                () -> assertThat(question.digest().toHex())
                        .isEqualTo("8da3807820f048cfb968ea03824fd024738eac306102ec28ed7caa616ba457e8"),
                () -> assertThat(surrogate).isNotEqualTo(question));
    }

    @Test
    @DisplayName("a map comparator cannot change canonical entry order")
    void ignoresMapComparatorForOrdering() {
        final SortedMap<String, String> natural = new TreeMap<>();
        natural.put("a", "1");
        natural.put("b", "2");
        final SortedMap<String, String> reverse = new TreeMap<>(Comparator.reverseOrder());
        reverse.putAll(natural);
        final ActionKey expected = KeyWriter.start("d").putSorted("m", natural).finish();
        assertAll(
                () -> assertThat(KeyWriter.start("d").putSorted("m", reverse).finish()).isEqualTo(expected),
                () -> assertThat(KeyWriter.start("d")
                        .putSorted("m", Collections.unmodifiableSortedMap(reverse)).finish()).isEqualTo(expected));
    }

    @Test
    @DisplayName("descriptions retain write order and escape ambiguous text")
    void describesRecordsWithEscapes() {
        final SortedMap<String, String> values = new TreeMap<>();
        values.put("b\n", "\u2028");
        values.put("a", "q\"\\\t\uD800");
        final KeyWriter writer = KeyWriter.start("d")
                .put("text", "a\nb\r")
                .put("number", -2L)
                .put("digest", Digest.of(new byte[0]))
                .putSorted("map", values);
        assertThat(writer.describe()).containsExactly(
                "domain = \"d\"",
                "\"text\" = \"a\\nb\\r\"",
                "\"number\" = -2",
                "\"digest\" = sha256:e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                "\"map\"[\"a\"] = \"q\\\"\\\\\\t\\u{D800}\"",
                "\"map\"[\"b\\n\"] = \"\\u{2028}\"");
    }

    @Test
    @DisplayName("field names are quoted and escaped in descriptions")
    void escapesFieldNames() {
        final List<String> description = KeyWriter.start("d").put("a\nb = \"x\"", "y").describe();
        assertThat(description).containsExactly(
                "domain = \"d\"", "\"a\\nb = \\\"x\\\"\" = \"y\"");
        assertThat(description).allMatch(line -> line.indexOf('\n') < 0 && line.indexOf('\r') < 0);
    }

    @Test
    @DisplayName("an empty map has an explicit description")
    void describesEmptyMap() {
        final KeyWriter writer = KeyWriter.start("d").putSorted("m", new TreeMap<>());
        assertThat(writer.describe()).containsExactly("domain = \"d\"", "\"m\" = {}");
    }

    @Test
    @DisplayName("finish is terminal while describe remains available")
    void enforcesSingleUseLifecycle() {
        final KeyWriter writer = KeyWriter.start("d").put("a", "b");
        writer.finish();
        assertAll(
                () -> assertThatThrownBy(() -> writer.put("c", "d"))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("finished"),
                () -> assertThatThrownBy(() -> writer.put("c", 1L)).isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> writer.put("c", Digest.of(new byte[0])))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> writer.putSorted("c", new TreeMap<>()))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(writer::finish).isInstanceOf(IllegalStateException.class),
                () -> assertThat(writer.describe()).containsExactly("domain = \"d\"", "\"a\" = \"b\""));
    }

    @Test
    @DisplayName("descriptions are immutable snapshots")
    void returnsImmutableDescriptionSnapshots() {
        final KeyWriter writer = KeyWriter.start("d");
        final List<String> snapshot = writer.describe();
        writer.put("a", "b");
        assertAll(
                () -> assertThat(snapshot).containsExactly("domain = \"d\""),
                () -> assertThatThrownBy(() -> snapshot.add("x"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("varints use shortest unsigned LEB128 encodings")
    void encodesVarintBoundaries() {
        assertAll(
                () -> assertThat(KeyWriter.encodeVarint(0)).containsExactly((byte) 0x00),
                () -> assertThat(KeyWriter.encodeVarint(127)).containsExactly((byte) 0x7f),
                () -> assertThat(KeyWriter.encodeVarint(128)).containsExactly((byte) 0x80, (byte) 0x01),
                () -> assertThat(KeyWriter.encodeVarint(16_384))
                        .containsExactly((byte) 0x80, (byte) 0x80, (byte) 0x01),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> KeyWriter.encodeVarint(-1)));
    }

    @Test
    @DisplayName("empty and null domains or fields are rejected")
    void rejectsInvalidNamesAndValues() {
        final SortedMap<String, String> nullValue = new TreeMap<>();
        nullValue.put("a", null);
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> KeyWriter.start(null)).withMessage("domain"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> KeyWriter.start(""))
                        .withMessageContaining("domain"),
                () -> assertThatNullPointerException().isThrownBy(() -> KeyWriter.start("d").put(null, "v"))
                        .withMessage("field"),
                () -> assertThatNullPointerException().isThrownBy(() -> KeyWriter.start("d").put("f", (String) null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> KeyWriter.start("d").put("f", (Digest) null))
                        .withMessage("value"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> KeyWriter.start("d").put("", "v"))
                        .withMessageContaining("field"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KeyWriter.start("d").putSorted("f", null))
                        .withMessage("values"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KeyWriter.start("d").putSorted("f", nullValue))
                        .withMessage("values value"));
    }
}
