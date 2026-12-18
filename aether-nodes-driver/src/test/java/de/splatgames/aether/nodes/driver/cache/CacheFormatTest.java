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

import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict cache layout classification and deterministic wire codecs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CacheFormatTest {

    @Test
    @DisplayName("cache-owned file names are classified by exact lower-case shapes")
    void classifiesFileNames() {
        final String hex = "0123456789abcdef".repeat(4);
        assertAll(
                () -> assertThat(CacheFormat.classify(hex + "-a")).isEqualTo(CacheFormat.Kind.ACTION),
                () -> assertThat(CacheFormat.classify(hex + "-d")).isEqualTo(CacheFormat.Kind.BLOB),
                () -> assertThat(CacheFormat.classify(hex.substring(1) + "-a"))
                        .isEqualTo(CacheFormat.Kind.OTHER),
                () -> assertThat(CacheFormat.classify(hex.toUpperCase(java.util.Locale.ROOT) + "-d"))
                        .isEqualTo(CacheFormat.Kind.OTHER),
                () -> assertThat(CacheFormat.classify(".aether-nodes-0123456789abcdef.tmp"))
                        .isEqualTo(CacheFormat.Kind.TEMPORARY),
                () -> assertThat(CacheFormat.classify(".aether-nodes-xyz.tmp"))
                        .isEqualTo(CacheFormat.Kind.OTHER),
                () -> assertThat(CacheFormat.classify("notes.txt")).isEqualTo(CacheFormat.Kind.OTHER));
    }

    @Test
    @DisplayName("the action line uses canonical unpadded fields")
    void writesTheActionLine() {
        final ActionKey key = new ActionKey(abcDigest());
        final byte[] bytes = CacheFormat.actionLine(key, emptyDigest(), 42L, 1_700_000_000_000_000_000L);
        assertThat(new String(bytes, StandardCharsets.US_ASCII)).isEqualTo(
                "v1 ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad "
                        + "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855 "
                        + "42 1700000000000000000\n");
        final CacheFormat.ActionLine parsed = CacheFormat.parseActionLine(bytes);
        assertAll(
                () -> assertThat(parsed).isNotNull(),
                () -> assertThat(parsed.action()).isEqualTo(abcDigest()),
                () -> assertThat(parsed.manifest()).isEqualTo(emptyDigest()),
                () -> assertThat(parsed.size()).isEqualTo(42L),
                () -> assertThat(parsed.epochNanos()).isEqualTo(1_700_000_000_000_000_000L));
    }

    @Test
    @DisplayName("malformed action lines are rejected without throwing")
    void rejectsMalformedActionLines() {
        final String valid = "v1 " + abcDigest().toHex() + ' ' + emptyDigest().toHex() + " 42 7\n";
        final byte[] prefix = Arrays.copyOf(valid.getBytes(StandardCharsets.US_ASCII), 100);
        final byte[] oversized = new byte[257];
        Arrays.fill(oversized, (byte) 'x');
        final List<byte[]> malformed = List.of(
                new byte[0],
                prefix,
                valid.replace("\n", "\r\n").getBytes(StandardCharsets.US_ASCII),
                valid.substring(0, valid.length() - 1).getBytes(StandardCharsets.US_ASCII),
                valid.replace("v1 ", "v1  ").getBytes(StandardCharsets.US_ASCII),
                valid.replace(abcDigest().toHex(), abcDigest().toHex().toUpperCase(java.util.Locale.ROOT))
                        .getBytes(StandardCharsets.US_ASCII),
                valid.replace("v1 ", "v2 ").getBytes(StandardCharsets.US_ASCII),
                valid.replace(" 42 7", " 01 7").getBytes(StandardCharsets.US_ASCII),
                valid.replace(" 42 7", " -1 7").getBytes(StandardCharsets.US_ASCII),
                valid.replace(" 42 7", " +1 7").getBytes(StandardCharsets.US_ASCII),
                valid.replace(" 42 7", " 10000000000000000000 7").getBytes(StandardCharsets.US_ASCII),
                valid.replace(" 42 7", " 9223372036854775808 7").getBytes(StandardCharsets.US_ASCII),
                valid.replace(" 42 7", " 67108865 7").getBytes(StandardCharsets.US_ASCII),
                oversized);
        for (final byte[] bytes : malformed) {
            assertThat(CacheFormat.parseActionLine(bytes)).isNull();
        }
        final byte[] zero = valid.replace(" 42 7", " 0 0").getBytes(StandardCharsets.US_ASCII);
        assertThat(CacheFormat.parseActionLine(zero)).isNotNull();
    }

    @Test
    @DisplayName("the result manifest has deterministic member and map order")
    void writesADeterministicManifest() {
        final OutputPath path = OutputPath.of("main.txt");
        final CacheEntry entry = CacheEntry.builder()
                .output(path, abcDigest())
                .artifact(path, OutputKind.OTHER)
                .diagnosticsDigest(emptyDigest())
                .recordedEnvironment("LANG", "C")
                .recordedEnvironment("HOME", null)
                .build();
        final SortedMap<Digest, Long> sizes = new TreeMap<>();
        sizes.put(abcDigest(), 3L);
        sizes.put(emptyDigest(), 0L);
        final String manifest = new String(CacheFormat.manifestBytes(entry, sizes), StandardCharsets.UTF_8);
        assertThat(manifest).isEqualTo(
                "{\"version\":1,\"outputs\":{\"main.txt\":\"ba7816bf8f01cfea414140de5dae2223"
                        + "b00361a396177a9cb410ff61f20015ad\"},\"artifacts\":{\"main.txt\":\"other\"},"
                        + "\"interface\":null,\"exports\":{},\"diagnostics\":\"e3b0c44298fc1c149afbf4c8996fb924"
                        + "27ae41e4649b934ca495991b7852b855\",\"files\":{},\"environment\":{\"HOME\":null,"
                        + "\"LANG\":\"C\"},\"blobs\":{\"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61"
                        + "f20015ad\":3,\"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\":0}}\n");
    }

    @Test
    @DisplayName("manifests round trip duplicate blobs, nulls, surrogates, and non-ASCII paths")
    void roundTripsManifests() {
        final OutputPath first = OutputPath.of("ä/ö.txt");
        final OutputPath second = OutputPath.of("copy.txt");
        final CacheEntry entry = CacheEntry.builder()
                .output(first, abcDigest())
                .output(second, abcDigest())
                .artifact(first, OutputKind.RESOURCE)
                .interfaceDigest(emptyDigest())
                .exportDigest("main", onesDigest())
                .diagnosticsDigest(emptyDigest())
                .recordedFile("\uD800", onesDigest())
                .recordedEnvironment("ABSENT", null)
                .recordedEnvironment("EMPTY", "")
                .recordedEnvironment("SURROGATE", "\uD800")
                .build();
        final SortedMap<Digest, Long> sizes = new TreeMap<>();
        sizes.put(abcDigest(), 3L);
        sizes.put(emptyDigest(), 0L);
        final byte[] firstBytes = CacheFormat.manifestBytes(entry, sizes);
        final byte[] secondBytes = CacheFormat.manifestBytes(entry, sizes);
        final CacheFormat.ParsedManifest parsed = CacheFormat.parseManifest(firstBytes);
        assertAll(
                () -> assertThat(firstBytes).isEqualTo(secondBytes),
                () -> assertThat(parsed).isNotNull(),
                () -> assertThat(parsed.entry()).isEqualTo(entry),
                () -> assertThat(parsed.sizes()).isEqualTo(sizes),
                () -> assertThat(parsed.entry().recordedEnvironment()).containsEntry("ABSENT", null),
                () -> assertThat(parsed.entry().recordedEnvironment()).containsEntry("EMPTY", ""),
                () -> assertThat(parsed.entry().recordedEnvironment()).containsEntry("SURROGATE", "\uD800"));
    }

    @Test
    @DisplayName("manifests reject missing members, wrong types, invalid kinds, and inconsistent blobs")
    void rejectsMalformedManifests() {
        final String empty = emptyDigest().toHex();
        final String base = "{\"version\":1,\"outputs\":{},\"artifacts\":{},\"interface\":null,"
                + "\"exports\":{},\"diagnostics\":\"" + empty + "\",\"files\":{},\"environment\":{},"
                + "\"blobs\":{\"" + empty + "\":0}}\n";
        final List<String> malformed = List.of(
                base.replace("\"outputs\":{},", ""),
                base.replace("\"artifacts\":{},", ""),
                base.replace("\"interface\":null,", ""),
                base.replace("\"exports\":{},", ""),
                base.replace("\"diagnostics\":\"" + empty + "\",", ""),
                base.replace("\"files\":{},", ""),
                base.replace("\"environment\":{},", ""),
                base.replace(",\"blobs\":{\"" + empty + "\":0}", ""),
                base.replace("\"version\":1", "\"version\":1.0"),
                base.replace("\"blobs\":{\"" + empty + "\":0}", "\"blobs\":{}"),
                base.replace(":0}}", ":1.0}}"),
                base.replace(":0}}", ":1e3}}"),
                base.replace(":0}}", ":-1}}"),
                base.replace(":0}}", ":\"0\"}}"),
                base.replace("\"artifacts\":{}", "\"artifacts\":{\"main\":\"library\"}"),
                base.replace("\"artifacts\":{}", "\"artifacts\":{\"main\":\"other\"}"),
                base.replace("\"environment\":{}", "\"environment\":{\"LANG\":1}"));
        for (final String text : malformed) {
            assertThat(CacheFormat.parseManifest(text.getBytes(StandardCharsets.UTF_8))).isNull();
        }
    }

    @Test
    @DisplayName("unknown manifest members are ignored for forward compatibility")
    void ignoresUnknownManifestMembers() {
        final String empty = emptyDigest().toHex();
        final String text = "{\"version\":1,\"unknown\":[1,2],\"outputs\":{},\"artifacts\":{},"
                + "\"interface\":null,\"exports\":{},\"diagnostics\":\"" + empty
                + "\",\"files\":{},\"environment\":{},\"blobs\":{\"" + empty + "\":0}}\n";
        assertThat(CacheFormat.parseManifest(text.getBytes(StandardCharsets.UTF_8))).isNotNull();
    }

    @Test
    @DisplayName("manifest byte limits accept the limit and reject one byte over")
    void requiresTheManifestSizeLimit() {
        assertAll(
                () -> CacheFormat.requireManifestSize(new byte[4], 4L),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CacheFormat.requireManifestSize(new byte[5], 4L))
                        .withMessage("result manifest exceeds 4 bytes"));
    }

    @Test
    @DisplayName("layout paths use the version directory and digest fan-out")
    void layoutPaths(@NotNull @TempDir final Path root) {
        final ActionKey key = new ActionKey(abcDigest());
        assertAll(
                () -> assertThat(root.relativize(CacheFormat.fanOutDirectory(root, abcDigest().toHex())).toString())
                        .isEqualTo(Path.of("v1", "ba").toString()),
                () -> assertThat(root.relativize(CacheFormat.actionFile(root, key)).toString())
                        .isEqualTo(Path.of("v1", "ba", abcDigest().toHex() + "-a").toString()),
                () -> assertThat(root.relativize(CacheFormat.blobFile(root, emptyDigest())).toString())
                        .isEqualTo(Path.of("v1", "e3", emptyDigest().toHex() + "-d").toString()));
    }

    /**
     * Returns the standard SHA-256 digest of empty bytes.
     *
     * @return fixed empty digest
     */
    @NotNull
    private static Digest emptyDigest() {
        return Digest.parseHex("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }

    /**
     * Returns the standard SHA-256 digest of {@code abc}.
     *
     * @return fixed {@code abc} digest
     */
    @NotNull
    private static Digest abcDigest() {
        return Digest.parseHex("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    /**
     * Returns a fixed distinct fingerprint digest.
     *
     * @return all-one digest
     */
    @NotNull
    private static Digest onesDigest() {
        return Digest.parseHex("1111111111111111111111111111111111111111111111111111111111111111");
    }
}
