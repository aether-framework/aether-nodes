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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.build.UnitResolver;
import de.splatgames.aether.nodes.driver.build.UnitScanner;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every compiled compiler build-plan and service-provider example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildSnippetsTest {

    @Test
    @DisplayName("renderPlan returns the literal stable two-job plan")
    void rendersPlan() {
        final String plan = BuildSnippets.renderPlan();
        Golden.assertMatches(
                Path.of("src/test/resources/examples/snippets/driver/plan.txt"), plan);
        assertTrue(plan.endsWith("\n"));
    }

    @Test
    @DisplayName("unitScanner resolves import lines into a naturally sorted set")
    void scansImports() throws Exception {
        final UnitScanner scanner = BuildSnippets.unitScanner();
        final SourceUnit source = SourceUnit.standalone(SourceText.of(
                "src:main.calc", "import z.calc\nignored\nimport a.calc\nimport missing.calc\n"));
        final UnitId a = new UnitId("src", "a.calc");
        final UnitId z = new UnitId("src", "z.calc");
        final Diagnostics diagnostics = Diagnostics.create();

        final UnitResolver resolver = new UnitResolver() {
            @Nullable
            @Override
            public UnitId resolve(@NotNull final UnitId from, @NotNull final String reference) {
                return switch (reference) {
                    case "a.calc" -> a;
                    case "z.calc" -> z;
                    default -> null;
                };
            }

            @Nullable
            @Override
            public UnitId resolve(@NotNull final SourceUnit from, @NotNull final String reference) {
                return this.resolve(a, reference);
            }
        };
        final SortedSet<UnitId> dependencies = scanner.dependencies(source, resolver, diagnostics);

        assertAll(
                () -> assertEquals(new TreeSet<>(List.of(a, z)), dependencies),
                () -> assertTrue(diagnostics.finish().isEmpty()));
    }

    @Test
    @DisplayName("unitCompiler and interfaceCodec expose their declared shapes")
    void constructsServices() {
        final UnitCompiler<Void> compiler = BuildSnippets.unitCompiler();
        final InterfaceCodec<SortedMap<String, String>> codec = BuildSnippets.interfaceCodec();

        assertAll(
                () -> assertNotNull(compiler),
                () -> assertEquals(1, codec.formatVersion()));
    }
}
