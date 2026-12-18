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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes bounded lineage additions, sweeps and lookup invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapFuzzTest {

    @FuzzTest
    @DisplayName("bounded lineage operations preserve publication limits and live references")
    void lineageOperations(@NotNull final FuzzedDataProvider data) {
        final int maxUnits = data.consumeInt(1, 16);
        final int maxAllocated = data.consumeInt(1, 64);
        final int maxIncludeDepth = data.consumeInt(1, 4);
        final SourceLimits limits = SourceLimits.defaults()
                .withMaxUnits(maxUnits)
                .withMaxAllocatedIds(maxAllocated)
                .withMaxIncludeDepth(maxIncludeDepth);
        final SourceMap map = SourceMap.create(limits);

        int operations = 0;
        while (data.remainingBytes() > 0 && operations < 512) {
            operations++;
            final int beforeSize = map.size();
            final List<SourceUnit> beforeUnits = map.units();
            try {
                final int operation = data.consumeInt(0, 4);
                if (operation == 0) {
                    final int key = data.consumeInt(0, 3);
                    final int content = data.consumeInt(0, 2);
                    map.addRoot(
                            SourceText.of("r" + key, "v" + content), ResourceId.virtual("r" + key));
                } else if (operation == 1) {
                    final List<SourceUnit> live = map.units();
                    if (!live.isEmpty()) {
                        final SourceUnit parent = live.get(data.consumeInt(0, live.size() - 1));
                        final int key = data.consumeInt(0, 3);
                        map.addIncluded(
                                parent.span(0, 0), SourceText.of("i" + key, "x"),
                                ResourceId.virtual("i" + key));
                    }
                } else if (operation == 2) {
                    final List<SourceUnit> live = map.units();
                    final Span cause = live.isEmpty() || data.consumeBoolean()
                            ? null
                            : live.get(data.consumeInt(0, live.size() - 1)).span(0, 0);
                    map.addSynthetic(
                            SourceText.of("generated", data.consumeBoolean() ? "x" : "y"),
                            "d" + data.consumeInt(0, 3), cause);
                } else if (operation == 3) {
                    final int keepMask = data.consumeInt(0, 15);
                    map.sweep((final SourceUnit root) -> {
                        final String name = root.name();
                        final int key = name.charAt(name.length() - 1) - '0';
                        return (keepMask & (1 << key)) != 0;
                    });
                    for (final SourceUnit unit : map.units()) {
                        if (map.isSuperseded(unit.id())) {
                            throw new AssertionError("sweep retained a superseded unit");
                        }
                    }
                } else {
                    final SourceId id = SourceId.of(data.consumeInt(0, 80));
                    final SourceUnit found = map.findUnit(id);
                    try {
                        final SourceUnit required = map.unit(id);
                        if (required != found) {
                            throw new AssertionError("required and optional lookups disagreed");
                        }
                    } catch (final IllegalArgumentException exception) {
                        if (found != null) {
                            throw new AssertionError("required lookup rejected a live unit", exception);
                        }
                    }
                }
            } catch (final SourceLimitException exception) {
                if (map.size() != beforeSize || !map.units().equals(beforeUnits)) {
                    throw new AssertionError("limit failure changed the map", exception);
                }
            }

            if (map.size() < beforeSize) {
                throw new AssertionError("allocated-id count decreased");
            }
            final List<SourceUnit> live = map.units();
            if (live.size() > maxUnits) {
                throw new AssertionError("live-unit limit was exceeded");
            }
            for (final SourceUnit unit : live) {
                if (unit.includeDepth() > maxIncludeDepth) {
                    throw new AssertionError("include-depth limit was exceeded");
                }
                if (unit.parent() != null && map.findUnit(unit.parent().id()) != unit.parent()) {
                    throw new AssertionError("live unit references a removed parent");
                }
            }
            final int maximumChunks = (map.size() + 1_023) / 1_024;
            if (map.retainedChunkCount() > maximumChunks) {
                throw new AssertionError("retained chunk count exceeds allocated-id coverage");
            }
        }
    }
}
