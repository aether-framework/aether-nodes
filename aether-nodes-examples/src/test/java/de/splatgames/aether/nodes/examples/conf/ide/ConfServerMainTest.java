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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.rpc.endpoint.JsonRpcEndpoint;
import de.splatgames.aether.nodes.json.rpc.transport.Framing;
import de.splatgames.aether.nodes.json.rpc.transport.StreamTransport;
import de.splatgames.aether.nodes.json.rpc.transport.TransportLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the real configuration server entry point over child-process standard I/O.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfServerMainTest {

    /**
     * Seconds allowed for each child response and orderly process termination.
     */
    private static final long CHILD_SECONDS = 30L;

    /**
     * Seconds allowed after forced cleanup of a failed child.
     */
    private static final long CLEANUP_SECONDS = 60L;

    @Test
    @Timeout(60)
    @DisplayName("starts a child JVM and serves an orderly LSP session over standard I/O")
    void mainServesOverStdio(@TempDir @NotNull final Path temporary) throws Exception {
        final String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        final List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", executable).toString());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(ConfServer.class.getName());
        command.add("--stdio");
        final Path stderr = temporary.resolve("conf-server.stderr");
        final ProcessBuilder launcher = new ProcessBuilder(command);
        launcher.environment().put("JDK_JAVA_OPTIONS", "-Dconf.server.test=true");
        launcher.environment().remove("JDK_JAVA_OPTIONS");
        final Process child = launcher.redirectError(stderr.toFile()).start();

        try {
            try (JsonRpcEndpoint client = JsonRpcEndpoint.builder(StreamTransport.of(
                    child.getInputStream(), child.getOutputStream(),
                    Framing.CONTENT_LENGTH, TransportLimits.defaults())).build()) {
                client.start();
                final JsonValue initialized = client.request("initialize", Json.parse("""
                        {"processId":null,"rootUri":null,"capabilities":{}}
                        """)).result().get(CHILD_SECONDS, TimeUnit.SECONDS);
                final JsonObject result = (JsonObject) initialized;
                final JsonObject serverInfo = (JsonObject) result.require("serverInfo");
                final JsonObject capabilities = (JsonObject) result.require("capabilities");
                assertEquals("\"conf-ls\"", Json.write(serverInfo.require("name")));
                assertEquals("true", Json.write(capabilities.require("hoverProvider")));

                client.notify("initialized", JsonObject.empty());
                final JsonValue shutdown = client.request("shutdown", null)
                        .result().get(CHILD_SECONDS, TimeUnit.SECONDS);
                assertSame(JsonNull.INSTANCE, shutdown);
                client.notify("exit", null);
            }

            assertTrue(child.waitFor(CHILD_SECONDS, TimeUnit.SECONDS),
                    "child JVM did not stop within 30 seconds");
            assertEquals(0, child.exitValue());
            assertEquals("", Files.readString(stderr, StandardCharsets.UTF_8));
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                assertTrue(child.waitFor(CLEANUP_SECONDS, TimeUnit.SECONDS),
                        "child JVM did not stop after forced cleanup");
            }
        }
    }
}
