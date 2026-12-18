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

import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies table schema builder snapshots, declaration options, duplicates, and depth limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TableSchemaTest {

    @Test
    @DisplayName("declarations retain order type shape and decoded options")
    void exposesDeclarationsAndOptions() {
        final TableSchema schema = TableSchema.builder()
                .key("host", ValueTypes.string(),
                        KeyOption.required(), KeyOption.documentation("listening address"))
                .key("port", ValueTypes.integer(),
                        KeyOption.defaultValue(IntegerValue.of(8080)),
                        KeyOption.deprecated("server.listen"))
                .table("tls", nested -> nested.key("enabled", ValueTypes.bool()))
                .additionalKeys(ValueTypes.any())
                .build();

        assertAll(
                () -> assertThat(schema.keyNames()).containsExactly("host", "port", "tls"),
                () -> assertThat(schema.keyType("host")).isSameAs(ValueTypes.string()),
                () -> assertThat(schema.keyType("tls")).isNull(),
                () -> assertThat(schema.table("tls")).isNotNull(),
                () -> assertThat(schema.table("host")).isNull(),
                () -> assertThat(schema.additionalKeys()).isSameAs(ValueTypes.any()),
                () -> assertThat(schema.isRequired("host")).isTrue(),
                () -> assertThat(schema.defaultValue("port")).isEqualTo(IntegerValue.of(8080)),
                () -> assertThat(schema.isDeprecated("port")).isTrue(),
                () -> assertThat(schema.replacement("port")).isEqualTo("server.listen"),
                () -> assertThat(schema.documentation("host")).isEqualTo("listening address"),
                () -> assertThat(schema.documentation("missing")).isNull());
    }

    @Test
    @DisplayName("exact declaration and option duplicates fail immediately")
    void rejectsDuplicateDeclarationsAndOptions() {
        final TableSchema.Builder duplicate = TableSchema.builder().key("x", ValueTypes.integer());
        final TableSchema.Builder options = TableSchema.builder();
        final TableSchema.Builder additional = TableSchema.builder().additionalKeys(ValueTypes.any());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> duplicate.table("x", nested -> { }))
                        .withMessage("schema name already declared: x"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.key(
                                "x", ValueTypes.integer(), KeyOption.required(), KeyOption.required()))
                        .withMessage("option required already declared for key x"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> additional.additionalKeys(ValueTypes.string()))
                        .withMessage("additional keys already declared"));
    }

    @Test
    @DisplayName("nested callbacks cannot re-enter a parent with the pending declaration name")
    void rejectsReentrantDuplicateDeclarations() {
        final TableSchema.Builder outer = TableSchema.builder();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> outer.table("a", nested -> outer.key("a", ValueTypes.integer())))
                .withMessage("schema name already declared: a");
    }

    @Test
    @DisplayName("nested callbacks are snapshotted and a throwing body leaves its parent unchanged")
    void snapshotsNestedBuildersAtomically() {
        final AtomicReference<TableSchema.Builder> escaped = new AtomicReference<>();
        final TableSchema.Builder parent = TableSchema.builder();
        parent.table("child", nested -> {
            nested.key("before", ValueTypes.integer());
            escaped.set(nested);
        });
        escaped.get().key("after", ValueTypes.integer());
        final TableSchema first = parent.build();
        final IllegalStateException failure = new IllegalStateException("body failed");

        assertThatThrownBy(() -> parent.table("bad", nested -> {
            throw failure;
        })).isSameAs(failure);
        parent.key("bad", ValueTypes.string());
        final TableSchema second = parent.build();

        assertAll(
                () -> assertThat(first.table("child").keyNames()).containsExactly("before"),
                () -> assertThat(second.keyNames()).containsExactly("child", "bad"),
                () -> assertThat(first.keyNames()).containsExactly("child"),
                () -> assertThat(first).isNotEqualTo(parent.build()));
    }

    @Test
    @DisplayName("schema construction enforces one-line user descriptions and named nulls")
    void validatesUserDescriptionsAndNulls() {
        final ValueType multiline = new ValueType() {
            @Override
            @NotNull
            public String describe() {
                return "first\nsecond";
            }

            @Override
            public boolean check(@NotNull final de.splatgames.aether.nodes.kit.config.value.ConfigValue value,
                    @NotNull final CheckContext context
            ) {
                return true;
            }
        };

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TableSchema.builder().key("x", multiline))
                        .withMessage("type description must be one line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TableSchema.builder().key("x", null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TableSchema.builder().table("x", null))
                        .withMessage("body"));
    }

    @Test
    @DisplayName("table schema depth accepts 64 nodes and rejects 65")
    void boundsSchemaDepth() {
        ValueType depth63 = ValueTypes.integer();
        for (int index = 0; index < 62; index++) {
            depth63 = ValueTypes.list(depth63);
        }
        final ValueType accepted = depth63;
        final TableSchema maximum = TableSchema.builder().key("x", accepted).build();
        final ValueType depth64 = ValueTypes.list(accepted);

        assertAll(
                () -> assertThat(maximum.keyNames()).containsExactly("x"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TableSchema.builder().key("x", depth64).build())
                        .withMessage("schema nesting exceeds 64 levels"));
    }

    @Test
    @DisplayName("text lists at most eight declared names")
    void boundsTextRendering() {
        final TableSchema.Builder builder = TableSchema.builder();
        for (int index = 0; index < 10; index++) {
            builder.key("k" + index, ValueTypes.integer());
        }

        assertThat(builder.build().toString())
                .isEqualTo("TableSchema[k0, k1, k2, k3, k4, k5, k6, k7, ...]");
    }
}
