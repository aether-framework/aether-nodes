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
package de.splatgames.aether.nodes.lsp.protocol.structure;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative selection-range chains and precise recursive paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspSelectionRangeTest {

    @Test
    @DisplayName("selection ranges round-trip parent chains and cache depth")
    void roundTripsParentChain() {
        final LspSelectionRange parent = LspSelectionRange.of(range(3), null);
        final LspSelectionRange value = LspSelectionRange.of(range(1), parent);
        final String json = "{\"range\":{\"start\":{\"line\":1,\"character\":0},"
                + "\"end\":{\"line\":1,\"character\":1}},\"parent\":{\"range\":{"
                + "\"start\":{\"line\":3,\"character\":0},"
                + "\"end\":{\"line\":3,\"character\":1}}}}";
        assertAll(
                () -> assertThat(value.depth()).isEqualTo(2),
                () -> assertThat(value.parent()).isSameAs(parent),
                () -> assertThat(Json.write(LspSelectionRange.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspSelectionRange.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThat(LspSelectionRange.CODEC.decode(Json.parse(
                        "{\"range\":{\"start\":{\"line\":1,\"character\":0},"
                                + "\"end\":{\"line\":1,\"character\":1}},\"parent\":null}")))
                        .isEqualTo(LspSelectionRange.of(range(1), null)),
                () -> assertThat(value.toString()).contains("depth=2"));
    }

    @Test
    @DisplayName("selection range decode failures retain all parent segments")
    void preservesNestedFailurePath() {
        final String json = "{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":0}},\"parent\":{\"range\":{"
                + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":0}},"
                + "\"parent\":{\"range\":{\"start\":{\"line\":-1,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":0}}}}}";
        assertAll(
                () -> assertThatThrownBy(() -> LspSelectionRange.CODEC.decode(Json.parse(json)))
                        .hasMessage("expected an integer in [0, 2147483647], found -1"
                                + " at /parent/parent/range/start/line"),
                () -> assertThatThrownBy(() -> LspSelectionRange.CODEC.decode(Json.parse(
                                "{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                                        + "\"end\":{\"line\":0,\"character\":0}},\"parent\":1}")))
                        .hasMessage("expected an object, found a number at /parent"));
    }

    @Test
    @DisplayName("selection range rejects a null required range")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullRange() {
        assertThatNullPointerException().isThrownBy(() -> LspSelectionRange.of(null, null)).withMessage("range");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("one-hundred-thousand-deep selection ranges stay iterative on a small stack")
    void handlesDeepChainsOnSmallStack() throws Throwable {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                LspSelectionRange left = null;
                LspSelectionRange right = null;
                for (int depth = 0; depth < 100_000; depth++) {
                    left = LspSelectionRange.of(range(depth & 7), left);
                    right = LspSelectionRange.of(range(depth & 7), right);
                }
                if (!left.equals(right) || left.hashCode() != right.hashCode()
                        || left.depth() != 100_000 || !left.toString().contains("depth=100000")) {
                    throw new AssertionError("deep selection range value operations disagreed");
                }
                final JsonValue encoded = LspSelectionRange.CODEC.encode(left);
                final LspSelectionRange decoded = LspSelectionRange.CODEC.decode(encoded);
                if (!decoded.equals(left)) {
                    throw new AssertionError("deep selection range codec did not round-trip");
                }
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "lsp-selection-range-deep", 256 * 1024);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000L);

        assertThat(thread.isAlive()).as("deep selection-range work completed").isFalse();
        if (failure.get() != null) {
            throw failure.get();
        }
    }

    /**
     * Creates a one-character range on one line.
     *
     * @param line line number
     * @return range
     */
    @org.jetbrains.annotations.NotNull
    private static LspRange range(final int line) {
        return new LspRange(new LspPosition(line, 0), new LspPosition(line, 1));
    }
}
