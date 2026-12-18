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

package de.splatgames.aether.nodes.examples.snippets.kit.config;

import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.schema.ConfigSchema;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every result comment beside the compiled configuration schema snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigSchemaSnippetsTest {

    @Test
    @DisplayName("complete schema snippet applies and validates its default")
    void completeSchemaCommentsMatch() {
        final ConfigSchemaSnippets.SchemaExample example = ConfigSchemaSnippets.configSchema();

        assertAll(
                () -> assertFalse(example.result().hasErrors()),
                () -> assertEquals(8080L, example.config().integer("server", "port")));
    }

    @Test
    @DisplayName("partial schema snippet hands its remainder to the core schema")
    void partialSchemaCommentsMatch() {
        final var results = ConfigSchemaSnippets.configSchemaPartial();

        assertAll(
                () -> assertNotNull(results.getFirst().remainder().find(
                        ConfigPath.of("server", "port"))),
                () -> assertFalse(results.get(1).hasErrors()));
    }

    @Test
    @DisplayName("custom pair type validates both nested strings with indexed paths")
    void customValueTypeCommentsMatch() {
        final ConfigSchema schema = ConfigSchema.builder()
                .key("pair", ConfigSchemaSnippets.configValueType())
                .build();
        final var valid = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("pair"), ListValue.of(
                        StringValue.of("left"), StringValue.of("right")), null)
                .build()
                .resolve()
                .configOrThrow();
        final var invalid = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("pair"), ListValue.of(
                        StringValue.of("left"), IntegerValue.of(1)), null)
                .build()
                .resolve()
                .configOrThrow();

        assertAll(
                () -> assertTrue(schema.validate(valid).diagnostics().isEmpty()),
                () -> assertEquals(
                        "`pair[1]` expects string, found integer",
                        schema.validate(invalid).diagnostics().get(0).message().toPlainString()));
    }
}
