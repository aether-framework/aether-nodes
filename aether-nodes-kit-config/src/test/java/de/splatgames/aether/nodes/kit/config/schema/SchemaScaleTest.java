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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins linear validation and remainder behavior over many table prefixes and resolved leaves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SchemaScaleTest {

    /**
     * Number of distinct unknown first segments.
     */
    private static final int TABLE_COUNT = 2_000;

    /**
     * Number of leaves per unknown table.
     */
    private static final int ENTRIES_PER_TABLE = 10;

    /**
     * Shared generated configuration.
     */
    @NotNull
    private static ResolvedConfig config;

    /**
     * Builds the shared resolved input outside individual measurements.
     */
    @BeforeAll
    static void buildInput() {
        final Layer layer = Layer.of("scale", 10);
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        for (int table = 0; table < TABLE_COUNT; table++) {
            for (int entry = 0; entry < ENTRIES_PER_TABLE; entry++) {
                builder.set(
                        layer,
                        ConfigPath.of("unknown" + table, "key" + entry),
                        IntegerValue.of(entry),
                        null);
            }
        }
        config = builder.build().resolve().configOrThrow();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("exhaustive validation deduplicates 20,000 leaves to 2,000 unknown prefixes")
    void validatesUnknownPrefixesExhaustively() {
        final ValidationResult result = ConfigSchema.builder().build().validate(config);

        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(TABLE_COUNT),
                () -> assertThat(result.diagnostics().codeIds()).containsOnly("AN1040"),
                () -> assertThat(result.checkedEntries()).isZero(),
                () -> assertThat(result.remainder().entries()).isEmpty());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("partial validation retains all 20,000 unknown leaves")
    void retainsUnknownPrefixesPartially() {
        final ValidationResult result = ConfigSchema.builder().build()
                .validate(config, ValidationOptions.partial());

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.checkedEntries()).isZero(),
                () -> assertThat(result.remainder().entries()).hasSize(TABLE_COUNT * ENTRIES_PER_TABLE));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("additional table keys describe all 20,000 leaves")
    void validatesManyDescribedEntries() {
        final ConfigSchema schema = ConfigSchema.builder()
                .additionalKeys(ValueTypes.table(TableSchema.builder()
                        .additionalKeys(ValueTypes.integer())
                        .build()))
                .build();
        final ValidationResult result = schema.validate(config);

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.checkedEntries()).isEqualTo(TABLE_COUNT * ENTRIES_PER_TABLE),
                () -> assertThat(result.remainder().entries()).isEmpty());
    }

    @Test
    @Timeout(value = 500, unit = TimeUnit.MILLISECONDS)
    @DisplayName("reused schema tables do not expand without defaults or required keys")
    void avoidsExpandingSharedOptionalSchemaTables() {
        TableSchema shared = TableSchema.builder().key("value", ValueTypes.integer()).build();
        for (int level = 0; level < 20; level++) {
            final TableSchema child = shared;
            shared = TableSchema.builder()
                    .key("left", ValueTypes.table(child))
                    .key("right", ValueTypes.table(child))
                    .build();
        }
        final ConfigSchema schema = ConfigSchema.builder().key("root", ValueTypes.table(shared)).build();

        assertThat(schema.validate(ResolvedConfig.empty()).diagnostics()).isEmpty();
    }
}
