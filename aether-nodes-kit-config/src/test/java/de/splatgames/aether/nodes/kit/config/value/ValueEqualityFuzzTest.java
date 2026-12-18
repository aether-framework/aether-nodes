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

package de.splatgames.aether.nodes.kit.config.value;

import com.code_intelligence.jazzer.api.CannedFuzzedDataProvider;
import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.driver.FuzzedDataProviderImpl;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes structural equality, site-independent sameness, symmetry, and hash consistency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueEqualityFuzzTest {

    /**
     * Maximum generated nesting depth.
     */
    private static final int MAX_DEPTH = 64;

    /**
     * Maximum number of generated value nodes.
     */
    private static final int MAX_NODES = 256;

    /**
     * Binary replay input that selects a non-empty table before consuming its scalar child.
     */
    private static final byte[] FLAT_TABLE_SEED = {0, 0, 0, 0, 0, 0, 0, 1, 2, 1, 9};

    /**
     * Binary replay input that selects a list containing another non-empty list.
     */
    private static final byte[] NESTED_LIST_SEED = {0, 0, 0, 0, 0, 0, 0, 42, 2, 1, 8, 1, 8};

    /**
     * Stable computation identity shared by generated deferred values and their transformed copies.
     */
    @NotNull
    private static final DeferredComputation COMPUTATION = context -> NullValue.INSTANCE;

    @FuzzTest
    void structuralLawsHold(@NotNull final FuzzedDataProvider data) {
        final ConfigValue first = generate(data, 0, new int[]{MAX_NODES});
        assertRegressionSeedShape(data, first);
        final ConfigValue reordered = reorderTables(first);
        final ConfigValue resited = removeSites(first);
        final ConfigValue second = generate(data, 0, new int[]{MAX_NODES});

        assertThat(first.equals(first)).isTrue();
        assertThat(first.sameAs(first)).isTrue();
        assertThat(first).isEqualTo(reordered);
        assertThat(first.hashCode()).isEqualTo(reordered.hashCode());
        assertThat(first.sameAs(resited)).isTrue();
        assertThat(first.equals(second)).isEqualTo(second.equals(first));
        assertThat(first.sameAs(second)).isEqualTo(second.sameAs(first));
        if (first.equals(second)) {
            assertThat(first.sameAs(second)).isTrue();
            assertThat(first.hashCode()).isEqualTo(second.hashCode());
        }
    }

    @Test
    @DisplayName("seed recipes reach non-empty table and nested list values")
    void seedRecipesReachContainers() {
        final ConfigValue table = generateSeed(List.of(9, 1, 2, 1L, false, false));
        final ConfigValue list = generateSeed(List.of(8, 1, 8, 1, 2, 42L, false, false));

        assertAll(
                () -> assertThat(table).isInstanceOf(TableValue.class),
                () -> assertThat(((TableValue) table).entries()).isNotEmpty(),
                () -> assertThat(list).isInstanceOf(ListValue.class),
                () -> assertThat(((ListValue) list).elements()).isNotEmpty(),
                () -> assertThat(((ListValue) list).elements().getFirst().value()).isInstanceOf(ListValue.class));
    }

    /**
     * Generates one value from a recorded fuzz-data recipe without requiring the fuzzing agent.
     *
     * @param replies the values returned by the generator's fuzz-data calls
     * @return the first value generated from the recipe
     */
    @NotNull
    private static ConfigValue generateSeed(@NotNull final List<Object> replies) {
        return generate(CannedFuzzedDataProvider.create(replies), 0, new int[]{MAX_NODES});
    }

    /**
     * Verifies that the binary replay seeds exercise the container cases their names describe.
     *
     * <p>Jazzer provides {@link FuzzedDataProviderImpl} while replaying binary resources. Other providers occur only
     * while fuzzing, where arbitrary data must be accepted without a shape requirement.
     *
     * @param data the provider used for the fuzz invocation
     * @param value the first generated value
     */
    private static void assertRegressionSeedShape(@NotNull final FuzzedDataProvider data,
            @NotNull final ConfigValue value
    ) {
        if (data instanceof final FuzzedDataProviderImpl provider) {
            if (Arrays.equals(provider.getJavaData(), FLAT_TABLE_SEED)) {
                assertThat(value).isInstanceOfSatisfying(TableValue.class,
                        table -> assertThat(table.entries()).isNotEmpty());
            }
            if (Arrays.equals(provider.getJavaData(), NESTED_LIST_SEED)) {
                assertThat(value).isInstanceOfSatisfying(ListValue.class, list -> {
                    assertThat(list.elements()).isNotEmpty();
                    assertThat(list.elements().getFirst().value()).isInstanceOf(ListValue.class);
                });
            }
        }
    }

    /**
     * Generates one bounded value tree while decrementing a shared node budget.
     *
     * @param data the fuzz input
     * @param depth the current depth
     * @param remaining one-element mutable node budget
     * @return a generated value
     */
    @NotNull
    private static ConfigValue generate(@NotNull final FuzzedDataProvider data,
            final int depth,
            @NotNull final int[] remaining
    ) {
        remaining[0]--;
        final int choice = depth >= MAX_DEPTH || remaining[0] <= 0
                ? data.consumeInt(0, 7)
                : data.consumeInt(0, 9);
        return switch (choice) {
            case 0 -> NullValue.INSTANCE;
            case 1 -> BooleanValue.of(data.consumeBoolean());
            case 2 -> IntegerValue.of(data.consumeLong());
            case 3 -> FloatValue.of(data.consumeDouble());
            case 4 -> StringValue.of(data.consumeString(8));
            case 5 -> UnknownValue.of(data.consumeString(8));
            case 6 -> new DeferredValue(COMPUTATION, site(data));
            case 7 -> new OpaqueValue(data.consumeString(8), "fuzz");
            case 8 -> generateList(data, depth, remaining);
            case 9 -> generateTable(data, depth, remaining);
            default -> throw new AssertionError("unreachable generated choice " + choice);
        };
    }

    /**
     * Generates a bounded list whose elements consume the shared node budget.
     *
     * @param data the fuzz input
     * @param depth the current depth
     * @param remaining the shared node budget
     * @return a generated list
     */
    @NotNull
    private static ListValue generateList(@NotNull final FuzzedDataProvider data,
            final int depth,
            @NotNull final int[] remaining
    ) {
        final int count = data.consumeInt(0, Math.min(4, Math.max(0, remaining[0])));
        final List<ListValue.Element> elements = new ArrayList<>(count);
        for (int index = 0; index < count && remaining[0] > 0; index++) {
            elements.add(new ListValue.Element(generate(data, depth + 1, remaining), site(data)));
        }
        return new ListValue(elements);
    }

    /**
     * Generates a bounded table with deterministic unique keys.
     *
     * @param data the fuzz input
     * @param depth the current depth
     * @param remaining the shared node budget
     * @return a generated table
     */
    @NotNull
    private static TableValue generateTable(@NotNull final FuzzedDataProvider data,
            final int depth,
            @NotNull final int[] remaining
    ) {
        final int count = data.consumeInt(0, Math.min(4, Math.max(0, remaining[0])));
        final List<TableValue.Entry> entries = new ArrayList<>(count);
        for (int index = 0; index < count && remaining[0] > 0; index++) {
            entries.add(new TableValue.Entry(
                    "k" + index,
                    generate(data, depth + 1, remaining),
                    site(data),
                    site(data)));
        }
        return new TableValue(entries);
    }

    /**
     * Produces a small optional source site from fuzz data.
     *
     * @param data the fuzz input
     * @return a valid site, or {@code null}
     */
    @Nullable
    private static Span site(@NotNull final FuzzedDataProvider data) {
        if (!data.consumeBoolean()) {
            return null;
        }
        final int start = data.consumeInt(0, 100);
        final int length = data.consumeInt(0, 4);
        return Span.of(data.consumeInt(0, 2), start, start + length);
    }

    /**
     * Copies a value tree while reversing every table's insertion order.
     *
     * @param value the source value
     * @return the copied value with reversed tables
     */
    @NotNull
    private static ConfigValue reorderTables(@NotNull final ConfigValue value) {
        return switch (value) {
            case final ListValue list -> {
                final List<ListValue.Element> elements = new ArrayList<>(list.elements().size());
                for (final ListValue.Element element : list.elements()) {
                    elements.add(new ListValue.Element(reorderTables(element.value()), element.site()));
                }
                yield new ListValue(elements);
            }
            case final TableValue table -> {
                final List<TableValue.Entry> entries = new ArrayList<>(table.entries().size());
                for (final TableValue.Entry entry : table.entries()) {
                    entries.add(new TableValue.Entry(
                            entry.key(), reorderTables(entry.value()), entry.keySite(), entry.valueSite()));
                }
                Collections.reverse(entries);
                yield new TableValue(entries);
            }
            default -> value;
        };
    }

    /**
     * Copies a value tree while replacing every provenance site with {@code null}.
     *
     * @param value the source value
     * @return the site-free copy
     */
    @NotNull
    private static ConfigValue removeSites(@NotNull final ConfigValue value) {
        return switch (value) {
            case final ListValue list -> {
                final List<ListValue.Element> elements = new ArrayList<>(list.elements().size());
                for (final ListValue.Element element : list.elements()) {
                    elements.add(new ListValue.Element(removeSites(element.value()), null));
                }
                yield new ListValue(elements);
            }
            case final TableValue table -> {
                final List<TableValue.Entry> entries = new ArrayList<>(table.entries().size());
                for (final TableValue.Entry entry : table.entries()) {
                    entries.add(new TableValue.Entry(entry.key(), removeSites(entry.value()), null, null));
                }
                yield new TableValue(entries);
            }
            case final DeferredValue deferred -> new DeferredValue(deferred.computation(), null);
            default -> value;
        };
    }
}
