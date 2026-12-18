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

package de.splatgames.aether.nodes.driver.build.internal;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the diagnostics-cache parser and iterative source-table reconstruction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticsBlobFuzzTest {

    /**
     * Driver-code registry for exact diagnostic decoding.
     */
    @NotNull
    private static final CodeRegistry CODES = CodeRegistry.builder()
            .addAll(List.of(DriverCodes.values()))
            .build();

    @FuzzTest
    void replay(@NotNull final byte @NotNull [] data) {
        final RecordingResolver resolver = new RecordingResolver(
                ResourceResolvers.denyAll(), List.of(), Path.of("/").toAbsolutePath(),
                Map.of(), new InputRecorder());
        final DiagnosticsBlob.Replay replay = DiagnosticsBlob.replay(
                data, SourceMap.create(), Map.of(), resolver, CODES, Cancellation.NONE);

        assertThat(replay.exact() ? replay.diagnostics() : replay.detail()).isNotNull();
    }
}
