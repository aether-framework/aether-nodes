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
package de.splatgames.aether.nodes.lsp;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.rpc.RpcResponse;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeConfigurationParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspDidChangeWatchedFilesParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspFileEvent;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspSetTraceParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspTraceValue;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes short mixed lifecycle and synchronization sessions over the in-memory client.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class LanguageServerFuzzTest {

    /**
     * Maximum operations performed by one replay input.
     */
    private static final int MAX_OPERATIONS = 40;

    /**
     * Stable document URI used by synchronization operations.
     */
    private static final String URI = "file:///fuzz.tiny";

    @FuzzTest
    @DisplayName("random protocol sessions retain lifecycle semantics without internal errors")
    void randomSessionsKeepTheServerAlive(@NotNull final byte[] data) {
        Objects.requireNonNull(data, "data");
        State state = State.UNINITIALIZED;
        int expectedExit = 1;
        boolean exited = false;
        final LspTestClient client = LspTestClient.start(
                TestRoutes.addTo(LanguageServer.builder(LspTestLanguage.features())));
        try {
            final int operations = Math.min(data.length, MAX_OPERATIONS);
            for (int index = 0; index < operations && !exited; index++) {
                final int value = Byte.toUnsignedInt(data[index]);
                switch (value % 13) {
                    case 0 -> {
                        final RpcResponse response = client.requestRaw("initialize",
                                LspInitializeParams.CODEC.encode(initializeParams()));
                        if (state == State.UNINITIALIZED && response.error() == null) {
                            state = State.INITIALIZED;
                            client.notify("initialized", JsonObject.empty());
                        }
                    }
                    case 1 -> client.requestRaw("initialize", JsonObject.empty());
                    case 2 -> client.notify("initialized", JsonObject.empty());
                    case 3 -> client.open(URI, "tiny", fuzzText(value));
                    case 4 -> client.change(URI, List.of(new LspContentChange(
                            new LspRange(new LspPosition(value & 3, value & 7),
                                    new LspPosition((value >>> 2) & 3, (value >>> 1) & 7)),
                            fuzzText(value >>> 1))));
                    case 5 -> client.close(URI);
                    case 6 -> client.notify("workspace/didChangeConfiguration",
                            LspDidChangeConfigurationParams.CODEC.encode(new LspDidChangeConfigurationParams(
                                    JsonObject.builder().put("fuzz", value).build())));
                    case 7 -> client.notify("workspace/didChangeWatchedFiles",
                            LspDidChangeWatchedFilesParams.CODEC.encode(new LspDidChangeWatchedFilesParams(List.of(
                                    new LspFileEvent((value & 16) == 0 ? URI : "file:///bad uri",
                                            LspFileEvent.CHANGED)))));
                    case 8 -> client.notify("$/setTrace", LspSetTraceParams.CODEC.encode(new LspSetTraceParams(
                            LspTraceValue.values()[value % LspTraceValue.values().length])));
                    case 9 -> client.requestRaw("test/text", JsonObject.builder().put("uri", URI).build());
                    case 10 -> client.requestRaw("test/unknown", JsonObject.empty());
                    case 11 -> {
                        final RpcResponse response = client.requestRaw("shutdown", null);
                        if (state == State.INITIALIZED && response.error() == null) {
                            state = State.SHUTDOWN;
                        }
                    }
                    case 12 -> {
                        expectedExit = state == State.SHUTDOWN ? 0 : 1;
                        client.notify("exit", null);
                        exited = true;
                    }
                    default -> throw new AssertionError("unreachable operation");
                }
            }

            if (!exited) {
                final RpcResponse barrier = client.requestRaw("test/barrier", JsonObject.empty());
                switch (state) {
                    case UNINITIALIZED -> assertThat(barrier.error().code()).isEqualTo(-32002);
                    case INITIALIZED -> assertThat(barrier.error()).isNull();
                    case SHUTDOWN -> assertThat(barrier.error().code()).isEqualTo(-32600);
                }
            }
            assertThat(client.notifications())
                    .noneMatch(notification -> notification.toString().contains("internal error["));

            if (!exited) {
                if (state == State.INITIALIZED) {
                    assertThat(client.requestRaw("shutdown", null).error()).isNull();
                    state = State.SHUTDOWN;
                }
                expectedExit = state == State.SHUTDOWN ? 0 : 1;
                client.notify("exit", null);
            }
            client.close();
            assertThat(client.exitCode()).isEqualTo(expectedExit);
        } finally {
            client.close();
        }
    }

    @Test
    @DisplayName("regression seeds exercise lifecycle, synchronization and malformed operation shapes")
    void seedsReachIntendedShapes() throws IOException {
        assertThat(shapes(seed("lifecycle")))
                .containsExactlyInAnyOrder(Shape.INITIALIZE, Shape.SHUTDOWN, Shape.EXIT);
        assertThat(shapes(seed("sync-edits")))
                .containsExactlyInAnyOrder(Shape.INITIALIZE, Shape.OPEN, Shape.CHANGE, Shape.REQUEST);
        assertThat(shapes(seed("garbage")))
                .containsExactlyInAnyOrder(Shape.INVALID_INITIALIZE, Shape.WATCHED, Shape.UNKNOWN);
    }

    /**
     * Reads one committed fuzz input through the class loader used by regression replay.
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String resource = "de/splatgames/aether/nodes/lsp/LanguageServerFuzzTestInputs/"
                + "randomSessionsKeepTheServerAlive/" + name;
        try (InputStream input = LanguageServerFuzzTest.class.getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                throw new AssertionError("missing fuzz seed " + name);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Creates valid minimal initialize parameters.
     *
     * @return initialization parameters
     */
    @NotNull
    private static LspInitializeParams initializeParams() {
        return new LspInitializeParams(
                null, null, null, null, ClientCapabilityPresets.minimal(), null, null, null);
    }

    /**
     * Converts one byte-derived value to a short UTF-16 stress string.
     *
     * @param value unsigned-derived value
     * @return short text
     */
    @NotNull
    private static String fuzzText(final int value) {
        final String[] values = {"", "a", "\r\n", "𐐀", "é", "!"};
        return values[Math.floorMod(value, values.length)];
    }

    /**
     * Classifies seed operation bytes without consuming extra data.
     *
     * @param data seed bytes
     * @return reached operation shapes
     */
    @NotNull
    private static Set<Shape> shapes(@NotNull final byte[] data) {
        final EnumSet<Shape> result = EnumSet.noneOf(Shape.class);
        for (final byte item : data) {
            result.add(switch (Byte.toUnsignedInt(item) % 13) {
                case 0 -> Shape.INITIALIZE;
                case 1 -> Shape.INVALID_INITIALIZE;
                case 3 -> Shape.OPEN;
                case 4 -> Shape.CHANGE;
                case 7 -> Shape.WATCHED;
                case 9 -> Shape.REQUEST;
                case 10 -> Shape.UNKNOWN;
                case 11 -> Shape.SHUTDOWN;
                case 12 -> Shape.EXIT;
                default -> Shape.OTHER;
            });
        }
        return result;
    }

    /**
     * Tracked server lifecycle states before exit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {
        /**
         * Initialize has not succeeded.
         */
        UNINITIALIZED,
        /**
         * Initialize succeeded and ordinary traffic is accepted.
         */
        INITIALIZED,
        /**
         * Shutdown succeeded and only exit remains accepted.
         */
        SHUTDOWN
    }

    /**
     * Coarse operation shapes pinned by regression seeds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Shape {
        /**
         * Valid initialization attempt.
         */
        INITIALIZE,
        /**
         * Invalid initialization attempt.
         */
        INVALID_INITIALIZE,
        /**
         * Document open.
         */
        OPEN,
        /**
         * Incremental document change.
         */
        CHANGE,
        /**
         * Watched-file notification.
         */
        WATCHED,
        /**
         * Typed text request.
         */
        REQUEST,
        /**
         * Unknown request.
         */
        UNKNOWN,
        /**
         * Shutdown request.
         */
        SHUTDOWN,
        /**
         * Exit notification.
         */
        EXIT,
        /**
         * Any shape not relevant to the seed assertions.
         */
        OTHER
    }
}
