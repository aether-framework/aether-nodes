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

package de.splatgames.aether.nodes.architecture.support;

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Verifies completeness and consistency of the framework code-allocation table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeAllocationsTest {

    @Test
    @DisplayName("contains twenty-nine code-enum allocations")
    void hasTwentyNineAllocations() {
        assertThat(CodeAllocations.all()).hasSize(29);
    }

    @Test
    @DisplayName("allocates pairwise disjoint numeric ranges across the table")
    void rangesAreDisjointAcrossTheTable() {
        final List<CodeRange> ranges = CodeAllocations.all().stream()
                .flatMap((final CodeAllocation allocation) -> allocation.ranges().stream())
                .sorted(Comparator.comparingInt(CodeRange::first))
                .toList();

        for (int index = 1; index < ranges.size(); index++) {
            assertThat(ranges.get(index).first())
                    .as("first number of range %s", ranges.get(index))
                    .isGreaterThan(ranges.get(index - 1).last());
        }
    }

    @Test
    @DisplayName("keeps every sub-range within a framework-space range")
    void rangesLieInFrameworkRanges() {
        for (final CodeAllocation allocation : CodeAllocations.all()) {
            for (final CodeRange range : allocation.ranges()) {
                final boolean enclosed = CodeSpace.FRAMEWORK.ranges().stream().anyMatch(
                        (final CodeRange framework) -> framework.first() <= range.first()
                                && framework.last() >= range.last());
                assertThat(enclosed).as("framework range containing %s of %s", range, allocation.binaryName()).isTrue();
            }
        }
    }

    @Test
    @DisplayName("uses unique binary names and lock-file simple names")
    void namesAreUnique() {
        assertThat(CodeAllocations.all()).extracting(CodeAllocation::binaryName).doesNotHaveDuplicates();
        assertThat(CodeAllocations.all()).extracting(CodeAllocation::simpleName).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("allocates each enum to the module that owns its package")
    void modulesOwnTheirPackages() {
        for (final CodeAllocation allocation : CodeAllocations.all()) {
            final ModuleMap.ModuleSpec module = Objects.requireNonNull(ModuleMap.find(allocation.module()));
            assertThat(ModuleMap.ownerOf(allocation.packageName())).isEqualTo(allocation.module());
            assertThat(module.published()).as("published module %s", allocation.module()).isTrue();
        }
    }

    @Test
    @DisplayName("leaves parser-combinator and reserved pipeline numbers unallocated")
    void excludesReservedNumbers() {
        for (final CodeAllocation allocation : CodeAllocations.all()) {
            assertThat(allocation.contains(504)).as("number 504 in %s", allocation.binaryName()).isFalse();
            for (int number = 250; number <= 269; number++) {
                assertThat(allocation.contains(number))
                        .as("number %s in %s", number, allocation.binaryName())
                        .isFalse();
            }
        }
    }

    @Test
    @DisplayName("retains the split parse, split pipeline and reporting allocations")
    void findsLiteralAllocations() {
        final CodeAllocation parse = Objects.requireNonNull(
                CodeAllocations.find("de.splatgames.aether.nodes.parse.ParseCodes"));
        final CodeAllocation pipeline = Objects.requireNonNull(
                CodeAllocations.find("de.splatgames.aether.nodes.pipeline.PipelineCodes"));
        final CodeAllocation reporting = Objects.requireNonNull(
                CodeAllocations.find("de.splatgames.aether.nodes.diagnostic.report.ReportingCodes"));

        assertThat(parse.ranges()).extracting(CodeRange::first, CodeRange::last)
                .containsExactly(tuple(200, 249), tuple(270, 299));
        assertThat(pipeline.ranges()).extracting(CodeRange::first, CodeRange::last)
                .containsExactly(tuple(500, 503), tuple(505, 519));
        assertThat(reporting.ranges()).extracting(CodeRange::first, CodeRange::last)
                .containsExactly(tuple(1_100, 1_199));
        assertThat(reporting.module()).isEqualTo("aether-nodes-core");
    }

    @Test
    @DisplayName("returns null for an absent binary name and rejects null")
    void handlesAbsentAndNullNames() {
        assertThat(CodeAllocations.find("de.splatgames.aether.nodes.nope.NopeCodes")).isNull();
        assertThatThrownBy(() -> CodeAllocations.find(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("binaryName");
    }
}
