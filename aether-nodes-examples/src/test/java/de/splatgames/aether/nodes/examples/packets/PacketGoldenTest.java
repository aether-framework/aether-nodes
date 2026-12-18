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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs packet-language corpus files against committed source, SMAP and diagnostic snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PacketGoldenTest {

    @TestFactory
    @DisplayName("packet-language golden inputs match every snapshot and every prefix remains total")
    @NotNull
    Stream<DynamicNode> golden() {
        final GoldenDirectory directory = GoldenDirectory.of(
                        Path.of("src/test/resources/examples/packets"), ".packets")
                .snapshot("generated", input -> Objects.requireNonNullElse(compile(input).java(), "<no output>\n"))
                .snapshot("smap", input -> Objects.requireNonNullElse(compile(input).smap(), "<no output>\n"))
                .snapshot("human", input -> compile(input).render())
                .check((name, input) -> {
                    compileEveryPrefix(input);
                    if (name.endsWith("crlf.packets")) {
                        assertTrue(input.contains("\r\n"), "CRLF packet corpus input was converted");
                    }
                })
                .errorPredicate(input -> compile(input).diagnostics().hasErrors());
        return AetherDynamicTests.golden(directory);
    }

    /**
     * Compiles one corpus input under the stable name used by naming diagnostics.
     *
     * @param input complete packet source
     * @return finished compilation
     */
    @NotNull
    private static PacketCompiler.Compilation compile(@NotNull final String input) {
        return PacketCompiler.compile("handshake.packets", input, "generated.packets");
    }

    /**
     * Compiles every UTF-16 prefix to prove malformed partial input remains a value result.
     *
     * @param input complete corpus source
     */
    private static void compileEveryPrefix(@NotNull final String input) {
        for (int end = 0; end <= input.length(); end++) {
            compile(input.substring(0, end));
        }
    }
}
