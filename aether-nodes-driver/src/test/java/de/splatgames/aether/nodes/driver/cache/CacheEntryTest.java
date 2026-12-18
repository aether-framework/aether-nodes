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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cache-entry builder invariants, immutable views, equality, and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CacheEntryTest {

    @Test
    @DisplayName("building requires diagnostics and consistent artifact and interface relationships")
    void validatesBuildRelationships() {
        final OutputPath missing = OutputPath.of("missing.bin");
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> CacheEntry.builder().build())
                        .withMessage("diagnostics digest is not set"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CacheEntry.builder()
                                .artifact(missing, OutputKind.OTHER)
                                .diagnosticsDigest(emptyDigest())
                                .build())
                        .withMessage("artifact missing.bin is not an output"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CacheEntry.builder()
                                .exportDigest("main", abcDigest())
                                .diagnosticsDigest(emptyDigest())
                                .build())
                        .withMessage("export digests require an interface digest"));
    }

    @Test
    @DisplayName("text map keys reject empty values and repeated outputs use the last digest")
    void validatesNamesAndUsesLastValue() {
        final OutputPath path = OutputPath.of("main.bin");
        final CacheEntry entry = CacheEntry.builder()
                .output(path, emptyDigest())
                .output(path, abcDigest())
                .diagnosticsDigest(emptyDigest())
                .build();
        assertAll(
                () -> assertThat(entry.outputs()).containsEntry(path, abcDigest()),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CacheEntry.builder().exportDigest("", abcDigest()))
                        .withMessage("export must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CacheEntry.builder().recordedFile("", abcDigest()))
                        .withMessage("name must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CacheEntry.builder().recordedEnvironment("", null))
                        .withMessage("variable must not be empty"));
    }

    @Test
    @DisplayName("entry maps are naturally ordered unmodifiable snapshots")
    void returnsUnmodifiableSortedViews() {
        final CacheEntry entry = CacheEntry.builder()
                .output(OutputPath.of("b"), abcDigest())
                .output(OutputPath.of("a"), emptyDigest())
                .recordedFile("b", abcDigest())
                .recordedFile("a", emptyDigest())
                .diagnosticsDigest(emptyDigest())
                .build();
        assertAll(
                () -> assertThat(entry.outputs().keySet()).extracting(OutputPath::value)
                        .containsExactly("a", "b"),
                () -> assertThat(entry.recordedFiles().keySet()).containsExactly("a", "b"),
                () -> assertThatThrownBy(() -> entry.outputs().put(OutputPath.of("c"), abcDigest()))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> entry.recordedFiles().put("c", abcDigest()))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("blob digests contain only outputs, interface, and diagnostics")
    void blobDigestsCollectOutputsInterfaceAndDiagnostics() {
        final CacheEntry entry = CacheEntry.builder()
                .output(OutputPath.of("main.bin"), abcDigest())
                .interfaceDigest(emptyDigest())
                .exportDigest("main", onesDigest())
                .diagnosticsDigest(emptyDigest())
                .recordedFile("include", onesDigest())
                .build();
        assertThat(entry.blobDigests()).containsExactly(abcDigest(), emptyDigest());
    }

    @Test
    @DisplayName("recorded absent environment values differ from unrecorded values")
    void distinguishesAbsentFromUnrecordedEnvironment() {
        final CacheEntry entry = CacheEntry.builder()
                .recordedEnvironment("ABSENT", null)
                .recordedEnvironment("EMPTY", "")
                .diagnosticsDigest(emptyDigest())
                .build();
        assertAll(
                () -> assertThat(entry.recordedEnvironment()).containsKey("ABSENT"),
                () -> assertThat(entry.recordedEnvironment().get("ABSENT")).isNull(),
                () -> assertThat(entry.recordedEnvironment()).containsEntry("EMPTY", ""),
                () -> assertThat(entry.recordedEnvironment()).doesNotContainKey("OTHER"));
    }

    @Test
    @DisplayName("the builder can be reused without changing earlier snapshots")
    void builderIsReusable() {
        final CacheEntry.Builder builder = CacheEntry.builder().diagnosticsDigest(emptyDigest());
        final CacheEntry first = builder.build();
        final CacheEntry second = builder.output(OutputPath.of("main.bin"), abcDigest()).build();
        assertAll(
                () -> assertThat(first.outputs()).isEmpty(),
                () -> assertThat(second.outputs()).containsOnlyKeys(OutputPath.of("main.bin")));
    }

    @Test
    @DisplayName("entry hash is deterministic and distinguishes artifact kinds and output digests")
    void hashesDeterministicallyAndApart() {
        final OutputPath path = OutputPath.of("run");
        final CacheEntry executable = CacheEntry.builder()
                .output(path, abcDigest())
                .artifact(path, OutputKind.EXECUTABLE)
                .diagnosticsDigest(emptyDigest())
                .build();
        final CacheEntry otherKind = CacheEntry.builder()
                .output(path, abcDigest())
                .artifact(path, OutputKind.OTHER)
                .diagnosticsDigest(emptyDigest())
                .build();
        final CacheEntry otherDigest = CacheEntry.builder()
                .output(path, emptyDigest())
                .artifact(path, OutputKind.EXECUTABLE)
                .diagnosticsDigest(emptyDigest())
                .build();
        assertAll(
                () -> assertThat(executable.hashCode()).isEqualTo(1_018_206_987),
                () -> assertThat(executable.hashCode()).isNotEqualTo(otherKind.hashCode()),
                () -> assertThat(executable.hashCode()).isNotEqualTo(otherDigest.hashCode()));
    }

    @Test
    @DisplayName("entry representation is bounded and names counts and central digests")
    void toStringIsBounded() {
        final CacheEntry entry = CacheEntry.builder()
                .output(OutputPath.of("main.bin"), abcDigest())
                .artifact(OutputPath.of("main.bin"), OutputKind.OTHER)
                .interfaceDigest(abcDigest())
                .exportDigest("main", emptyDigest())
                .diagnosticsDigest(emptyDigest())
                .recordedFile("include", abcDigest())
                .recordedEnvironment("LANG", "C")
                .build();
        assertThat(entry.toString()).isEqualTo(
                "CacheEntry[outputs=1, artifacts=1, "
                        + "interface=ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad, "
                        + "exports=1, diagnostics=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855, "
                        + "files=1, environment=1]");
    }

    @Test
    @DisplayName("builder setters reject null parameters by name")
    void rejectsNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheEntry.builder().output(null, abcDigest()))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheEntry.builder().output(OutputPath.of("a"), null))
                        .withMessage("digest"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheEntry.builder().artifact(OutputPath.of("a"), null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheEntry.builder().exportDigest(null, abcDigest()))
                        .withMessage("export"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheEntry.builder().diagnosticsDigest(null))
                        .withMessage("digest"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheEntry.builder().recordedFile(null, abcDigest()))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheEntry.builder().recordedEnvironment(null, "C"))
                        .withMessage("variable"));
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
     * Returns a digest whose bytes are all one.
     *
     * @return fixed distinct digest
     */
    @NotNull
    private static Digest onesDigest() {
        return Digest.parseHex("1111111111111111111111111111111111111111111111111111111111111111");
    }
}
