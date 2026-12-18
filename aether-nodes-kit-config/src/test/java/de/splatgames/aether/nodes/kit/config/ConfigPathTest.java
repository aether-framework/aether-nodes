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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.value.IterationOnlyList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable path construction, ordering, prefix tests, rendering, and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigPathTest {

    @Test
    @DisplayName("array and list factories copy their input")
    void factoriesCopyInput() {
        final String[] array = {"server", "port"};
        final List<String> list = new ArrayList<>(List.of("logging", "level"));
        final ConfigPath arrayPath = ConfigPath.of(array);
        final ConfigPath listPath = ConfigPath.of(list);

        array[0] = "changed";
        list.set(0, "changed");

        assertAll(
                () -> assertThat(arrayPath.segments()).containsExactly("server", "port"),
                () -> assertThat(listPath.segments()).containsExactly("logging", "level"),
                () -> assertThatThrownBy(() -> arrayPath.segments().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("factories reject null, missing, and empty segments")
    void factoriesRejectInvalidSegments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConfigPath.of((String[]) null))
                        .withMessage("segments"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConfigPath.of("a", null))
                        .withMessage("segments[1]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConfigPath.of((List<String>) null))
                        .withMessage("segments"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConfigPath.of(Arrays.asList("a", null)))
                        .withMessage("segments[1]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(ConfigPath::of)
                        .withMessage("a configuration path needs at least one segment"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConfigPath.of(List.of()))
                        .withMessage("a configuration path needs at least one segment"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConfigPath.of("a", ""))
                        .withMessage("segment 1 of a configuration path is empty"));
    }

    @Test
    @DisplayName("list factory validates a sequential list without indexed reads")
    void validatesSequentialListsInLinearTime() {
        final IterationOnlyList<String> source = new IterationOnlyList<>(List.of("server", "port"));

        final ConfigPath path = ConfigPath.of(source);

        assertAll(
                () -> assertThat(path.segments()).containsExactly("server", "port"),
                () -> assertThat(source.indexedReads()).isZero());
    }

    @Test
    @DisplayName("depth, last, parent, and child preserve segment boundaries")
    void navigatesBySegments() {
        final ConfigPath path = ConfigPath.of("server", "port");
        final ConfigPath parent = path.parent();

        assertAll(
                () -> assertThat(path.depth()).isEqualTo(2),
                () -> assertThat(path.last()).isEqualTo("port"),
                () -> assertThat(parent).isEqualTo(ConfigPath.of("server")),
                () -> assertThat(parent).isNotSameAs(path),
                () -> assertThat(ConfigPath.of("server").parent()).isNull(),
                () -> assertThat(path.child("tls")).isEqualTo(ConfigPath.of("server", "port", "tls")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> path.child(null))
                        .withMessage("segment"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> path.child(""))
                        .withMessage("segment 2 of a configuration path is empty"));
    }

    @Test
    @DisplayName("prefix tests compare complete exact segments")
    void testsSegmentPrefixes() {
        final ConfigPath path = ConfigPath.of("a", "b");

        assertAll(
                () -> assertThat(path.startsWith(path)).isTrue(),
                () -> assertThat(path.startsWith(ConfigPath.of("a"))).isTrue(),
                () -> assertThat(ConfigPath.of("ab").startsWith(ConfigPath.of("a"))).isFalse(),
                () -> assertThat(ConfigPath.of("a").startsWith(path)).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> path.startsWith(null))
                        .withMessage("prefix"));
    }

    @Test
    @DisplayName("natural order is segment-wise UTF-16 order with prefixes first")
    void comparesByUtf16Segments() {
        final ConfigPath prefix = ConfigPath.of("a");
        final ConfigPath child = ConfigPath.of("a", "z");
        final ConfigPath supplementary = ConfigPath.of("😀");
        final ConfigPath bmpHigh = ConfigPath.of("￿");

        assertAll(
                () -> assertThat(ConfigPath.of("B")).isLessThan(ConfigPath.of("a")),
                () -> assertThat(prefix).isLessThan(child),
                () -> assertThat(supplementary).isLessThan(bmpHigh),
                () -> assertThat(ConfigPath.of("a", "b").compareTo(ConfigPath.of("a", "b"))).isZero(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> prefix.compareTo(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("equality and hash use the ordered segment sequence")
    void comparesAndHashesSegments() {
        final ConfigPath first = ConfigPath.of("a", "b");
        final ConfigPath second = ConfigPath.of(List.of("a", "b"));

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).isNotEqualTo(ConfigPath.of("a.b")),
                () -> assertThat(first.hashCode()).isEqualTo(first.hashCode()));
    }

    @Test
    @DisplayName("text rendering quotes ambiguity and escapes controls on one line")
    void rendersQuotedSegments() {
        assertAll(
                () -> assertThat(ConfigPath.of("server", "port").toString()).isEqualTo("server.port"),
                () -> assertThat(ConfigPath.of("a.b", "c").toString()).isEqualTo("\"a.b\".c"),
                () -> assertThat(ConfigPath.of("say \"hi\"").toString()).isEqualTo("\"say \\\"hi\\\"\""),
                () -> assertThat(ConfigPath.of("back\\slash").toString()).isEqualTo("\"back\\\\slash\""),
                () -> assertThat(ConfigPath.of("a b").toString()).isEqualTo("\"a b\""),
                () -> assertThat(ConfigPath.of("a\nb").toString()).isEqualTo("\"a\\u000Ab\""),
                () -> assertThat(ConfigPath.of("tab\tx").toString()).isEqualTo("\"tab\\u0009x\""),
                () -> assertThat(ConfigPath.of("a b").toString()).isEqualTo("\"a b\""),
                () -> assertThat(ConfigPath.of("z\u200Bw").toString()).isEqualTo("\"z\\u200Bw\""),
                () -> assertThat(ConfigPath.of("x\u202Ey").toString()).isEqualTo("\"x\\u202Ey\""),
                () -> assertThat(ConfigPath.of("a\u2028b").toString()).isEqualTo("\"a\\u2028b\""),
                () -> assertThat(ConfigPath.of("\uFEFFpath").toString()).isEqualTo("\"\\uFEFFpath\""),
                () -> assertThat(ConfigPath.of("\uD800").toString()).isEqualTo("\uD800"));
    }

    @Test
    @DisplayName("nested repeated segments retain distinct hashes")
    void hashesRepeatedSegmentDepthApart() {
        final Set<Integer> hashes = new HashSet<>();
        ConfigPath path = ConfigPath.of("a");
        for (int depth = 1; depth <= 64; depth++) {
            hashes.add(path.hashCode());
            path = path.child("a");
        }

        assertThat(hashes).hasSize(64);
    }
}
