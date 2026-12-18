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

import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cache-write digest validation and array ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CacheWriteTest {

    @Test
    @DisplayName("blob content must match its digest key")
    void rejectsMismatchedContent() {
        final byte[] empty = new byte[0];
        final Digest emptyDigest = Digest.of(empty);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(emptyDigest).build();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CacheWrite.of(entry, Map.of(emptyDigest, new byte[]{1})))
                .withMessage("blob " + emptyDigest.toHex() + " does not match its content");
    }

    @Test
    @DisplayName("the supplied blob set must exactly match referenced digests")
    void requiresExactDigestSet() {
        final byte[] empty = new byte[0];
        final byte[] abc = "abc".getBytes(StandardCharsets.UTF_8);
        final Digest emptyDigest = Digest.of(empty);
        final Digest abcDigest = Digest.of(abc);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(emptyDigest).build();
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CacheWrite.of(entry, Map.of()))
                        .withMessage("missing blob " + emptyDigest.toHex()),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CacheWrite.of(entry, Map.of(emptyDigest, empty, abcDigest, abc)))
                        .withMessage("unreferenced blob " + abcDigest.toHex()));
    }

    @Test
    @DisplayName("input and returned arrays are defensive copies")
    void copiesBlobArraysInAndOut() {
        final byte[] bytes = "abc".getBytes(StandardCharsets.UTF_8);
        final Digest digest = Digest.of(bytes);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
        final CacheWrite write = CacheWrite.of(entry, Map.of(digest, bytes));
        bytes[0] = 'z';
        final byte[] first = write.blob(digest);
        first[1] = 'z';
        assertAll(
                () -> assertThat(first).containsExactly((byte) 'a', (byte) 'z', (byte) 'c'),
                () -> assertThat(write.blob(digest)).containsExactly((byte) 'a', (byte) 'b', (byte) 'c'));
    }

    @Test
    @DisplayName("byte count sums distinct referenced blob lengths")
    void sumsDistinctBlobBytes() {
        final byte[] empty = new byte[0];
        final byte[] abc = "abc".getBytes(StandardCharsets.UTF_8);
        final Digest emptyDigest = Digest.of(empty);
        final Digest abcDigest = Digest.of(abc);
        final CacheEntry entry = CacheEntry.builder()
                .output(OutputPath.of("first"), abcDigest)
                .output(OutputPath.of("second"), abcDigest)
                .diagnosticsDigest(emptyDigest)
                .build();
        final CacheWrite write = CacheWrite.of(entry, Map.of(emptyDigest, empty, abcDigest, abc));
        assertAll(
                () -> assertThat(write.digests()).containsExactly(abcDigest, emptyDigest),
                () -> assertThat(write.byteCount()).isEqualTo(3L),
                () -> assertThat(write.toString()).contains("blobs=2, bytes=3"));
    }

    @Test
    @DisplayName("unknown blob lookup names the digest")
    void rejectsUnknownBlob() {
        final byte[] empty = new byte[0];
        final Digest emptyDigest = Digest.of(empty);
        final Digest abcDigest = Digest.of("abc".getBytes(StandardCharsets.UTF_8));
        final CacheWrite write = CacheWrite.of(
                CacheEntry.builder().diagnosticsDigest(emptyDigest).build(),
                Map.of(emptyDigest, empty));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> write.blob(abcDigest))
                .withMessage("unknown blob " + abcDigest.toHex());
    }

    @Test
    @DisplayName("factory and lookup reject null by parameter name")
    void rejectsNull() {
        final byte[] empty = new byte[0];
        final Digest emptyDigest = Digest.of(empty);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(emptyDigest).build();
        final Map<Digest, byte[]> nullKey = new HashMap<>();
        nullKey.put(null, empty);
        final Map<Digest, byte[]> nullValue = new HashMap<>();
        nullValue.put(emptyDigest, null);
        final CacheWrite write = CacheWrite.of(entry, Map.of(emptyDigest, empty));
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheWrite.of(null, Map.of()))
                        .withMessage("entry"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheWrite.of(entry, null))
                        .withMessage("blobs"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheWrite.of(entry, nullKey))
                        .withMessage("blobs"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheWrite.of(entry, nullValue))
                        .withMessage("blobs"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> write.blob(null))
                        .withMessage("digest"));
    }
}
