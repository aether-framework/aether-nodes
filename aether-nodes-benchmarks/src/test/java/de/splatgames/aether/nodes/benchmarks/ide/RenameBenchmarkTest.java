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

package de.splatgames.aether.nodes.benchmarks.ide;

import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the smallest rename workload through its public API.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class RenameBenchmarkTest {

    @Test
    @DisplayName("every line has one edit, in one file, in fifty files and after an edit")
    void renamesEveryLine() {
        final RenameBenchmark benchmark = new RenameBenchmark();
        benchmark.lines = 5_000;
        benchmark.setUp();
        try {
            assertThat(benchmark.prepare())
                    .isEqualTo(RenameTarget.of(TextRange.of(15, 21)).withPlaceholder("target"));
            assertThat(edit(benchmark.oneFile())).hasToString("WorkspaceEdit[1 files, 5000 edits]");
            assertThat(edit(benchmark.fiftyFiles())).hasToString("WorkspaceEdit[50 files, 5000 edits]");
            assertThat(edit(benchmark.afterEdit())).hasToString("WorkspaceEdit[1 files, 5000 edits]");
        } finally {
            benchmark.tearDown();
        }
    }

    /**
     * Reads the edit of an answer.
     *
     * @param result answer that is no refusal
     * @return the edit
     */
    @NotNull
    private static WorkspaceEdit edit(@NotNull final RenameResult result) {
        return ((RenameResult.Edits) result).edit();
    }
}
