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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic manifest bytes and strict path-safe metadata reading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputManifestTest {

    @Test
    @DisplayName("manifest bytes use version 1 and sorted path metadata in fixed member order")
    void writesGoldenManifest() {
        final TreeMap<OutputPath, OutputManifest.Entry> entries = new TreeMap<>();
        entries.put(OutputPath.of("a/B.class"), new OutputManifest.Entry(
                "src:a.calc", Digest.of(new byte[]{'B'}), OutputKind.CLASS));

        final String text = new String(OutputManifest.bytes(entries), StandardCharsets.UTF_8);

        assertThat(text).isEqualTo(
                "{\"version\":1,\"outputs\":{\"a/B.class\":{\"job\":\"src:a.calc\","
                        + "\"digest\":\"df7e70e5021544f4834bbee64a9e3789febc4be81470df629cad6ddb03320a5c\","
                        + "\"kind\":\"class\"}}}\n");
    }

    @Test
    @DisplayName("manifest reading accepts unknown metadata but requires version and valid path keys")
    void readsValidManifest(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = directory.resolve("outputs.json");
        Files.writeString(file,
                "{\"version\":1,\"outputs\":{\"b\":null,\"a\":7},\"unknown\":true}\n",
                StandardCharsets.UTF_8);

        final OutputManifest.Load load = OutputManifest.readManifest(file);

        assertAll(
                () -> assertThat(load.invalid()).isFalse(),
                () -> assertThat(load.existed()).isTrue(),
                () -> assertThat(load.paths()).extracting(OutputPath::value).containsExactly("a", "b"));
    }

    @Test
    @DisplayName("invalid manifest shapes never expose cleanup paths")
    void rejectsInvalidManifests(@NotNull @TempDir final Path directory) throws IOException {
        final String[] invalid = {
            "[]",
            "{\"version\":2,\"outputs\":{}}",
            "{\"version\":1.0,\"outputs\":{}}",
            "{\"version\":1,\"outputs\":[]}",
            "{\"version\":1,\"outputs\":{\"../victim\":{}}}",
            "{\"version\":1,\"version\":1,\"outputs\":{}}"
        };
        for (int index = 0; index < invalid.length; index++) {
            final Path file = directory.resolve("invalid-" + index + ".json");
            Files.writeString(file, invalid[index], StandardCharsets.UTF_8);
            final OutputManifest.Load load = OutputManifest.readManifest(file);
            assertAll(
                    () -> assertThat(load.invalid()).isTrue(),
                    () -> assertThat(load.paths()).isEmpty());
        }
        final Path malformed = directory.resolve("malformed.json");
        Files.write(malformed, new byte[]{(byte) 0xff});
        assertThat(OutputManifest.readManifest(malformed).invalid()).isTrue();
    }

    @Test
    @DisplayName("a journal ignores a final line torn inside a UTF-8 character")
    void ignoresTornMultibyteJournalLine(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = directory.resolve("outputs.journal");
        Files.write(file, new byte[]{'\"', 'n', '.', 'c', 'l', 'a', 's', 's', '\"', '\n', '\"', (byte) 0xc3});

        final OutputManifest.Load load = OutputManifest.readJournal(file);

        assertAll(
                () -> assertThat(load.invalid()).isFalse(),
                () -> assertThat(load.paths()).containsExactly(OutputPath.of("n.class")));
    }

    @Test
    @DisplayName("an absent manifest is valid and distinct from a present empty manifest")
    void readsAbsentManifest(@NotNull @TempDir final Path directory) {
        final OutputManifest.Load load = OutputManifest.readManifest(directory.resolve("missing.json"));
        assertAll(
                () -> assertThat(load.invalid()).isFalse(),
                () -> assertThat(load.existed()).isFalse(),
                () -> assertThat(load.paths()).isEmpty());
    }

    @Test
    @DisplayName("journal reading accepts complete valid strings and ignores torn or invalid lines")
    void readsJournalLines(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = directory.resolve("outputs.journal");
        Files.writeString(file, "\"b\"\nnot-json\n\"a\"\n\"../bad\"\n\"torn", StandardCharsets.UTF_8);

        final OutputManifest.Load load = OutputManifest.readJournal(file);

        assertAll(
                () -> assertThat(load.invalid()).isFalse(),
                () -> assertThat(load.paths()).extracting(OutputPath::value).containsExactly("a", "b"));
    }
}
