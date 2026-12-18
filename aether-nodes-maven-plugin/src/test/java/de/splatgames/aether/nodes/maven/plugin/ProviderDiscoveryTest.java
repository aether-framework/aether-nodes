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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceConfigurationError;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic service discovery and provider-selection diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProviderDiscoveryTest {

    @Test
    @DisplayName("select rejects a null plugin realm by parameter name")
    void rejectsNullRealm() {
        assertThatThrownBy(() -> ProviderDiscovery.select(null, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("realm");
    }

    @Test
    @DisplayName("an empty realm reports AN0875 with or without a configured language")
    void reportsNoProvider(@TempDir @NotNull final Path directory) throws Exception {
        try (URLClassLoader realm = TestProviders.realm(directory)) {
            assertAll(
                    () -> assertThat(message(ProviderDiscovery.select(realm, null)))
                            .isEqualTo("error[AN0875]: no Aether Nodes compiler was found on the plugin class path"),
                    () -> assertThat(message(ProviderDiscovery.select(realm, "calc")))
                            .isEqualTo("error[AN0875]: no Aether Nodes compiler was found on the plugin class path"));
        }
    }

    @Test
    @DisplayName("one provider is selected automatically, by name, and for an empty language")
    void selectsOneProvider(@TempDir @NotNull final Path directory) throws Exception {
        try (URLClassLoader realm = TestProviders.realm(directory, TestProviders.Calc.class)) {
            assertAll(
                    () -> assertSelected(ProviderDiscovery.select(realm, null), TestProviders.Calc.class),
                    () -> assertSelected(ProviderDiscovery.select(realm, "calc"), TestProviders.Calc.class),
                    () -> assertSelected(ProviderDiscovery.select(realm, ""), TestProviders.Calc.class));
        }
    }

    @Test
    @DisplayName("ambiguous automatic selection is sorted independently of service declaration order")
    void sortsAmbiguousProviders(@TempDir @NotNull final Path directory) throws Exception {
        final String expected = "error[AN0876]: several compilers were found: calc "
                + "(de.splatgames.aether.nodes.maven.plugin.TestProviders$Calc), packets "
                + "(de.splatgames.aether.nodes.maven.plugin.TestProviders$Packets); set the language parameter or keep "
                + "one compiler on the plugin class path";
        try (URLClassLoader forward = TestProviders.realm(
                directory.resolve("forward"),
                TestProviders.Calc.class,
                TestProviders.Packets.class);
             URLClassLoader reverse = TestProviders.realm(
                     directory.resolve("reverse"),
                     TestProviders.Packets.class,
                     TestProviders.Calc.class)) {
            assertAll(
                    () -> assertThat(message(ProviderDiscovery.select(forward, null))).isEqualTo(expected),
                    () -> assertThat(message(ProviderDiscovery.select(reverse, null))).isEqualTo(expected));
        }
    }

    @Test
    @DisplayName("two providers of the configured language report only those matching providers")
    void reportsDuplicateLanguage(@TempDir @NotNull final Path directory) throws Exception {
        try (URLClassLoader realm = TestProviders.realm(
                directory,
                TestProviders.Packets.class,
                TestProviders.OtherCalc.class,
                TestProviders.Calc.class)) {
            assertThat(message(ProviderDiscovery.select(realm, "calc"))).isEqualTo(
                    "error[AN0876]: several compilers were found: calc "
                            + "(de.splatgames.aether.nodes.maven.plugin.TestProviders$Calc), calc "
                            + "(de.splatgames.aether.nodes.maven.plugin.TestProviders$OtherCalc); set the language "
                            + "parameter or keep one compiler on the plugin class path");
        }
    }

    @Test
    @DisplayName("an unknown configured language reports sorted distinct available languages")
    void reportsUnknownLanguage(@TempDir @NotNull final Path directory) throws Exception {
        try (URLClassLoader realm = TestProviders.realm(
                directory,
                TestProviders.Packets.class,
                TestProviders.OtherCalc.class,
                TestProviders.Calc.class)) {
            assertThat(message(ProviderDiscovery.select(realm, "xini"))).isEqualTo(
                    "error[AN0877]: no compiler for language `xini` was found (available: calc, packets)");
        }
    }

    @Test
    @DisplayName("a repeated service declaration still selects one provider")
    void ignoresRepeatedProviderClass(@TempDir @NotNull final Path directory) throws Exception {
        try (URLClassLoader realm = TestProviders.realmWithNames(
                directory,
                List.of(
                        "de.splatgames.aether.nodes.maven.plugin.TestProviders$Calc",
                        "de.splatgames.aether.nodes.maven.plugin.TestProviders$Calc"))) {
            assertSelected(ProviderDiscovery.select(realm, null), TestProviders.Calc.class);
        }
    }

    @Test
    @DisplayName("a provider returning no language becomes a named contract failure")
    void rejectsNullProviderLanguage(@TempDir @NotNull final Path directory) throws Exception {
        try (URLClassLoader realm = TestProviders.realm(directory, TestProviders.NullLanguage.class)) {
            assertThatThrownBy(() -> ProviderDiscovery.select(realm, null))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("compiler provider de.splatgames.aether.nodes.maven.plugin."
                            + "TestProviders$NullLanguage returned no language");
        }
    }

    @Test
    @DisplayName("provider construction failures and missing classes remain service configuration errors")
    void propagatesServiceConfigurationErrors(@TempDir @NotNull final Path directory) throws Exception {
        try (URLClassLoader throwing = TestProviders.realm(
                directory.resolve("throwing"),
                TestProviders.Throwing.class);
             URLClassLoader missing = TestProviders.realmWithNames(
                     directory.resolve("missing"),
                     List.of("missing.Provider"))) {
            assertAll(
                    () -> assertThatThrownBy(() -> ProviderDiscovery.select(throwing, null))
                            .isInstanceOf(ServiceConfigurationError.class),
                    () -> assertThatThrownBy(() -> ProviderDiscovery.select(missing, null))
                            .isInstanceOf(ServiceConfigurationError.class));
        }
    }

    /**
     * Asserts the concrete provider class carried by a successful selection.
     *
     * @param selection discovery result
     * @param type expected provider type
     */
    private static void assertSelected(@NotNull final ProviderSelection selection,
            @NotNull final Class<?> type) {
        assertThat(selection).isInstanceOf(ProviderSelection.Selected.class);
        final ProviderSelection.Selected selected = (ProviderSelection.Selected) selection;
        assertThat(selected.provider()).isInstanceOf(type);
    }

    /**
     * Renders a problem result as one short-format line.
     *
     * @param selection discovery result
     * @return rendered diagnostic without its final LF
     */
    @NotNull
    private static String message(@NotNull final ProviderSelection selection) {
        assertThat(selection).isInstanceOf(ProviderSelection.Problem.class);
        final ProviderSelection.Problem problem = (ProviderSelection.Problem) selection;
        final String rendered = ShortRenderer.standard().renderToString(
                DiagnosticList.of(List.of(problem.diagnostic())),
                SourceMap.create());
        return rendered.substring(0, rendered.length() - 1);
    }
}
