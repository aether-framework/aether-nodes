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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares seeded source-lineage operation sequences with a direct list-based model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapPropertyTest {

    /**
     * Small fixed resource alphabet that deliberately revisits interning keys.
     */
    private static final ResourceId[] RESOURCES = {
            ResourceId.virtual("r0"), ResourceId.virtual("r1"),
            ResourceId.virtual("r2"), ResourceId.virtual("r3")
    };

    /**
     * Small content alphabet that exercises equal versions, changes and reversions.
     */
    private static final String[] CONTENTS = {"zero", "one", "two"};

    @Test
    @DisplayName("seeded roots includes synthetics and sweeps agree with the naive lineage model")
    void comparesLineageOperationsWithModel() {
        final SplittableRandom random = new SplittableRandom(0x11EA6EL);
        for (int sequence = 0; sequence < 200; sequence++) {
            final SourceLimits limits = SourceLimits.defaults().withMaxUnits(64);
            final SourceMap map = SourceMap.create(limits);
            final Model model = new Model(64);
            for (int operation = 0; operation < 3_000; operation++) {
                final int kind = random.nextInt(5);
                if (kind == 0) {
                    addRoot(random, map, model);
                } else if (kind == 1) {
                    addIncluded(random, map, model);
                } else if (kind == 2) {
                    addSynthetic(random, map, model);
                } else if (kind == 3) {
                    sweep(random, map, model);
                    assertCompleteState(map, model);
                } else if (!model.entries.isEmpty()) {
                    final int id = random.nextInt(model.entries.size());
                    assertThat(map.findUnit(SourceId.of(id)) == null)
                            .isEqualTo(model.entries.get(id).removed);
                }
                assertThat(map.size()).isEqualTo(model.entries.size());
                assertThat(map.units()).hasSize(model.live);
            }
            assertCompleteState(map, model);
        }
    }

    @Test
    @DisplayName("ten thousand seeded expanded characters agree with a direct provenance model")
    void comparesExpansionQueriesWithCharacterModel() {
        final SplittableRandom random = new SplittableRandom(0x5E6D3A4L);
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abcdef"));
        final Span callSite = root.span(0, 1);
        int checked = 0;
        int expansion = 0;
        while (checked < 10_000) {
            final ExpansionBuilder builder = map.beginExpansion(
                    callSite, "E" + expansion, ExpansionKind.FUNCTION_MACRO)
                    .layout(ExpansionLayout.VIRTUAL);
            final int segmentCount = random.nextInt(1, 6);
            final StringBuilder expectedText = new StringBuilder();
            final ArrayList<Integer> expectedSpelling = new ArrayList<>();
            final ArrayList<Integer> expectedFile = new ArrayList<>();
            final ArrayList<Boolean> argument = new ArrayList<>();
            for (int segment = 0; segment < segmentCount; segment++) {
                final int choice = random.nextInt(3);
                if (choice == 0) {
                    final int offset = random.nextInt(root.length());
                    builder.appendCopied(root.span(offset, offset + 1), SegmentRole.ARGUMENT);
                    expectedText.append(root.text().charAt(offset));
                    expectedSpelling.add(offset);
                    expectedFile.add(offset);
                    argument.add(true);
                } else if (choice == 1) {
                    final int offset = random.nextInt(root.length());
                    builder.appendCopied(root.span(offset, offset + 1), SegmentRole.DEFINITION);
                    expectedText.append(root.text().charAt(offset));
                    expectedSpelling.add(offset);
                    expectedFile.add(-1);
                    argument.add(false);
                } else {
                    final char value = (char) ('m' + random.nextInt(10));
                    builder.appendSynthesized(String.valueOf(value));
                    expectedText.append(value);
                    expectedSpelling.add(-1);
                    expectedFile.add(-1);
                    argument.add(false);
                }
            }
            final SourceUnit unit = builder.finish();
            assertThat(unit.text().asString()).isEqualTo(expectedText.toString());
            for (int offset = 0; offset < unit.length() && checked < 10_000; offset++) {
                final Span location = unit.span(offset, offset + 1);
                final int spellingStart = expectedSpelling.get(offset);
                final int fileStart = expectedFile.get(offset);
                final Span spelling = spellingStart < 0 ? location : root.span(spellingStart, spellingStart + 1);
                final Span file = fileStart < 0 ? callSite : root.span(fileStart, fileStart + 1);
                assertThat(map.spelling(location)).isEqualTo(spelling);
                assertThat(map.fileLocation(location)).isEqualTo(file);
                if (argument.get(offset)) {
                    assertThat(map.mapDown(file)).contains(location);
                }
                checked++;
            }
            expansion++;
        }
    }

    /**
     * Applies one root-addition operation to both implementations.
     *
     * @param random the deterministic input source
     * @param map the production lineage
     * @param model the naive lineage
     */
    private static void addRoot(@NotNull final SplittableRandom random, @NotNull final SourceMap map,
                                @NotNull final Model model) {
        final int resourceIndex = random.nextInt(RESOURCES.length);
        final int contentIndex = random.nextInt(CONTENTS.length);
        final ResourceId resource = RESOURCES[resourceIndex];
        final SourceText text = SourceText.of("r" + resourceIndex, CONTENTS[contentIndex]);
        final String key = "R:" + resourceIndex;
        final String content = text.name() + "|" + text.asString();
        final ModelEntry expected = model.add(key, content, true, resourceIndex, new int[0]);
        final SourceUnit actual = tryAdd(() -> map.addRoot(text, resource));
        assertAddition(expected, actual);
    }

    /**
     * Applies one include-addition operation when a live parent exists.
     *
     * @param random the deterministic input source
     * @param map the production lineage
     * @param model the naive lineage
     */
    private static void addIncluded(@NotNull final SplittableRandom random, @NotNull final SourceMap map,
                                    @NotNull final Model model) {
        final ModelEntry parent = model.randomLive(random);
        if (parent == null) {
            return;
        }
        final int resourceIndex = random.nextInt(RESOURCES.length);
        final int contentIndex = random.nextInt(CONTENTS.length);
        final SourceText text = SourceText.of("inc", CONTENTS[contentIndex]);
        final String key = "I:" + parent.id + ":0:" + resourceIndex;
        final String content = text.name() + "|" + text.asString();
        final ModelEntry expected = model.add(key, content, false, -1, new int[]{parent.id});
        final SourceUnit actual = tryAdd(() -> map.addIncluded(
                Span.of(parent.id, 0, 0), text, RESOURCES[resourceIndex]));
        assertAddition(expected, actual);
    }

    /**
     * Applies one anchored synthetic-addition operation when a live cause exists.
     *
     * @param random the deterministic input source
     * @param map the production lineage
     * @param model the naive lineage
     */
    private static void addSynthetic(@NotNull final SplittableRandom random, @NotNull final SourceMap map,
                                     @NotNull final Model model) {
        final ModelEntry cause = model.randomLive(random);
        if (cause == null) {
            return;
        }
        final int description = random.nextInt(RESOURCES.length);
        final int contentIndex = random.nextInt(CONTENTS.length);
        final SourceText text = SourceText.of("synthetic", CONTENTS[contentIndex]);
        final String key = "S:" + cause.id + ":d" + description;
        final String content = text.name() + "|" + text.asString();
        final ModelEntry expected = model.add(key, content, false, -1, new int[]{cause.id});
        final SourceUnit actual = tryAdd(() -> map.addSynthetic(
                text, "d" + description, Span.of(cause.id, 0, 0)));
        assertAddition(expected, actual);
    }

    /**
     * Applies one root keep-mask sweep to both implementations.
     *
     * @param random the deterministic input source
     * @param map the production lineage
     * @param model the naive lineage
     */
    private static void sweep(@NotNull final SplittableRandom random, @NotNull final SourceMap map,
                              @NotNull final Model model) {
        final int keepMask = random.nextInt(1 << RESOURCES.length);
        final int expected = model.sweep(keepMask);
        final int actual = map.sweep((final SourceUnit root) -> {
            final String name = root.resource().displayName();
            final int resource = name.charAt(name.length() - 1) - '0';
            return (keepMask & (1 << resource)) != 0;
        });
        assertThat(actual).isEqualTo(expected);
    }

    /**
     * Captures either a successful addition or the sole expected source-limit failure.
     *
     * @param addition the production addition
     * @return the returned unit, or {@code null} when the live-unit limit rejects it
     */
    @Nullable
    private static SourceUnit tryAdd(@NotNull final Supplier<SourceUnit> addition) {
        try {
            return addition.get();
        } catch (final SourceLimitException exception) {
            assertThat(exception.limit()).isEqualTo(SourceLimit.UNITS);
            return null;
        }
    }

    /**
     * Compares one modeled addition result with the production result.
     *
     * @param expected the modeled unit, or {@code null} for a limit failure
     * @param actual the production unit, or {@code null} for a limit failure
     */
    private static void assertAddition(@Nullable final ModelEntry expected, @Nullable final SourceUnit actual) {
        if (expected == null) {
            assertThat(actual).isNull();
        } else {
            assertThat(actual).isNotNull();
            assertThat(actual.id().index()).isEqualTo(expected.id);
        }
    }

    /**
     * Compares every allocated slot, live id order and current root lookup.
     *
     * @param map the production lineage
     * @param model the naive lineage
     */
    private static void assertCompleteState(@NotNull final SourceMap map, @NotNull final Model model) {
        final List<Integer> expectedLive = new ArrayList<>();
        for (final ModelEntry entry : model.entries) {
            assertThat(map.findUnit(SourceId.of(entry.id)) == null).isEqualTo(entry.removed);
            if (!entry.removed) {
                expectedLive.add(entry.id);
                assertThat(map.isSuperseded(SourceId.of(entry.id))).isEqualTo(entry.superseded);
            }
        }
        assertThat(map.units()).extracting(SourceUnit::index).containsExactlyElementsOf(expectedLive);
        for (int resource = 0; resource < RESOURCES.length; resource++) {
            final ModelEntry expected = model.findRoot(resource);
            final SourceUnit actual = map.findRoot(RESOURCES[resource]);
            assertThat(actual == null ? null : actual.index())
                    .isEqualTo(expected == null ? null : expected.id);
        }
    }

    /**
     * Models interning metadata and topological sweep rules with ordinary lists.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Model {

        /**
         * Inclusive live-unit maximum.
         */
        private final int maxUnits;

        /**
         * Entries in permanent allocation order.
         */
        @NotNull
        private final List<ModelEntry> entries = new ArrayList<>();

        /**
         * Live versions for each key, current last.
         */
        @NotNull
        private final HashMap<String, List<ModelEntry>> versions = new HashMap<>();

        /**
         * Current live-entry count.
         */
        private int live;

        /**
         * Creates an empty model with one finite live-unit bound.
         *
         * @param maxUnits the positive live-unit maximum
         */
        private Model(final int maxUnits) {
            this.maxUnits = maxUnits;
        }

        /**
         * Interns or allocates one modeled unit using production version rules.
         *
         * @param key the stable operation key
         * @param content the complete content equality key
         * @param root whether the unit is a root
         * @param resource the root resource index, or {@code -1}
         * @param references lower allocated ids referenced by the origin
         * @return the interned or allocated entry, or {@code null} for a live-unit limit failure
         */
        @Nullable
        private ModelEntry add(@NotNull final String key, @NotNull final String content, final boolean root,
                               final int resource, @NotNull final int[] references) {
            final List<ModelEntry> keyVersions = this.versions.computeIfAbsent(
                    key, (final String ignored) -> new ArrayList<>());
            for (int index = keyVersions.size() - 1; index >= 0; index--) {
                final ModelEntry existing = keyVersions.get(index);
                if (existing.content.equals(content)) {
                    if (index != keyVersions.size() - 1) {
                        keyVersions.getLast().superseded = true;
                        existing.superseded = false;
                        keyVersions.remove(index);
                        keyVersions.add(existing);
                    }
                    return existing;
                }
            }
            if (this.live >= this.maxUnits) {
                if (keyVersions.isEmpty()) {
                    this.versions.remove(key);
                }
                return null;
            }
            if (!keyVersions.isEmpty()) {
                keyVersions.getLast().superseded = true;
            }
            final ModelEntry created = new ModelEntry(
                    this.entries.size(), key, content, root, resource, references);
            this.entries.add(created);
            keyVersions.add(created);
            this.live++;
            return created;
        }

        /**
         * Removes superseded, rejected and derived entries in allocation order.
         *
         * @param keepMask bit set of root resource indices to retain
         * @return the removed-entry count
         */
        private int sweep(final int keepMask) {
            int removed = 0;
            for (final ModelEntry entry : this.entries) {
                if (entry.removed) {
                    continue;
                }
                final boolean rejected = entry.root && !entry.superseded
                        && (keepMask & 1 << entry.resource) == 0;
                boolean missingReference = false;
                for (final int reference : entry.references) {
                    if (this.entries.get(reference).removed) {
                        missingReference = true;
                        break;
                    }
                }
                if (entry.superseded || rejected || missingReference) {
                    entry.removed = true;
                    entry.superseded = false;
                    this.live--;
                    removed++;
                    final List<ModelEntry> keyVersions = this.versions.get(entry.key);
                    keyVersions.remove(entry);
                    if (keyVersions.isEmpty()) {
                        this.versions.remove(entry.key);
                    }
                }
            }
            return removed;
        }

        /**
         * Selects a live entry uniformly by its rank in allocation order.
         *
         * @param random the deterministic input source
         * @return a live entry, or {@code null} when the model is empty
         */
        @Nullable
        private ModelEntry randomLive(@NotNull final SplittableRandom random) {
            if (this.live == 0) {
                return null;
            }
            int rank = random.nextInt(this.live);
            for (final ModelEntry entry : this.entries) {
                if (!entry.removed) {
                    if (rank == 0) {
                        return entry;
                    }
                    rank--;
                }
            }
            throw new AssertionError("live count disagreed with entries");
        }

        /**
         * Finds the current live root for one resource index.
         *
         * @param resource the resource index
         * @return the current root, or {@code null}
         */
        @Nullable
        private ModelEntry findRoot(final int resource) {
            final List<ModelEntry> roots = this.versions.get("R:" + resource);
            return roots == null ? null : roots.getLast();
        }
    }

    /**
     * Stores one naive allocation and mutable sweep state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ModelEntry {

        /**
         * Permanent allocation index.
         */
        private final int id;

        /**
         * Stable interning key.
         */
        @NotNull
        private final String key;

        /**
         * Complete content comparison key.
         */
        @NotNull
        private final String content;

        /**
         * Whether the entry participates in root predicates.
         */
        private final boolean root;

        /**
         * Root resource index, or {@code -1} for derived units.
         */
        private final int resource;

        /**
         * Lower allocation ids referenced by the origin.
         */
        @NotNull
        private final int[] references;

        /**
         * Whether a newer version currently owns the key.
         */
        private boolean superseded;

        /**
         * Whether a sweep has removed the unit.
         */
        private boolean removed;

        /**
         * Creates one allocation entry.
         *
         * @param id the allocation index
         * @param key the interning key
         * @param content the content equality key
         * @param root whether the unit is a root
         * @param resource the root resource index
         * @param references lower referenced ids
         */
        private ModelEntry(final int id, @NotNull final String key, @NotNull final String content,
                           final boolean root, final int resource, @NotNull final int[] references) {
            this.id = id;
            this.key = key;
            this.content = content;
            this.root = root;
            this.resource = resource;
            this.references = references;
        }
    }
}
