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

package de.splatgames.aether.nodes.process.isolation.internal.wire;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.jetbrains.annotations.NotNull;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes every isolation wire decoder and accepted-value fixpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IsolationWireFuzzTest {

    /**
     * All fixed-shape version-one codecs.
     */
    @NotNull
    private static final List<JsonCodec<?>> CODECS = List.of(
            IsolationWire.READY,
            IsolationWire.INITIALIZE,
            IsolationWire.WIRE_SOURCE,
            IsolationWire.BUDGET,
            IsolationWire.RUN,
            IsolationWire.TASK_STATS,
            IsolationWire.RUN_RESULT,
            IsolationWire.TASK_FAILURE);

    @FuzzTest
    void decodersAreTotalAndAcceptedValuesAreFixpoints(@NotNull final byte @NotNull [] input) {
        final JsonParseResult parsed = Json.readUtf8(input);
        if (parsed.value() == null) {
            return;
        }
        for (final JsonCodec<?> codec : CODECS) {
            assertFixpoint(codec, parsed.value());
        }
    }

    private static <T> void assertFixpoint(@NotNull final JsonCodec<T> codec, @NotNull final JsonValue input) {
        try {
            final T decoded = codec.decode(input);
            assertThat(codec.decode(codec.encode(decoded))).isEqualTo(decoded);
        } catch (final JsonDecodeException expected) {
            assertThat(expected.path()).isNotNull();
        }
    }
}
