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

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that arbitrary cache-format bytes never throw and successful parses round trip.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CacheFormatFuzzTest {

    @FuzzTest
    void parse(@NotNull final byte @NotNull [] data) {
        final CacheFormat.ActionLine action = CacheFormat.parseActionLine(data);
        if (action != null) {
            final byte[] encoded = CacheFormat.actionLine(
                    new ActionKey(action.action()), action.manifest(), action.size(), action.epochNanos());
            assertThat(encoded).isEqualTo(data);
        }
        final CacheFormat.ParsedManifest manifest = CacheFormat.parseManifest(data);
        if (manifest != null) {
            final byte[] encoded = CacheFormat.manifestBytes(manifest.entry(), manifest.sizes());
            final CacheFormat.ParsedManifest reparsed = CacheFormat.parseManifest(encoded);
            assertThat(reparsed).isNotNull();
            assertThat(reparsed.entry()).isEqualTo(manifest.entry());
            assertThat(reparsed.sizes()).isEqualTo(manifest.sizes());
        }
    }

    @Test
    @DisplayName("the valid action seed reaches action-line decoding")
    void replaysValidAction() throws IOException {
        assertThat(CacheFormat.parseActionLine(seed("valid-action"))).isNotNull();
    }

    @Test
    @DisplayName("the valid manifest seed reaches result-manifest decoding")
    void replaysValidManifest() throws IOException {
        assertThat(CacheFormat.parseManifest(seed("valid-manifest"))).isNotNull();
    }

    @Test
    @DisplayName("the torn manifest seed reaches rejected framing")
    void replaysTornManifest() throws IOException {
        assertThat(CacheFormat.parseManifest(seed("torn-manifest"))).isNull();
    }

    @Test
    @DisplayName("the null environment seed preserves recorded absence")
    void replaysNullEnvironment() throws IOException {
        final CacheFormat.ParsedManifest parsed = CacheFormat.parseManifest(seed("null-environment"));
        assertThat(parsed).isNotNull();
        assertThat(parsed.entry().recordedEnvironment()).containsEntry("ABSENT", null);
    }

    @Test
    @DisplayName("the CRLF action seed reaches strict line-ending rejection")
    void replaysCrlfAction() throws IOException {
        assertThat(CacheFormat.parseActionLine(seed("crlf-action"))).isNull();
    }

    /**
     * Loads one committed raw fuzz seed beside the test package.
     *
     * @param name seed file name
     * @return complete seed bytes
     * @throws IOException if the committed seed cannot be read
     */
    private static byte @NotNull [] seed(@NotNull final String name) throws IOException {
        final String resource = "CacheFormatFuzzTestInputs/parse/" + name;
        try (InputStream input = Objects.requireNonNull(
                CacheFormatFuzzTest.class.getResourceAsStream(resource), resource)) {
            return input.readAllBytes();
        }
    }
}
