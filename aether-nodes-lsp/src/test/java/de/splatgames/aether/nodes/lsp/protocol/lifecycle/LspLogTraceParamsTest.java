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
package de.splatgames.aether.nodes.lsp.protocol.lifecycle;

import de.splatgames.aether.nodes.json.Json;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies trace-log message and verbose-detail handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspLogTraceParamsTest {

    @Test
    @DisplayName("log-trace omits absent verbose detail and bounds peer text")
    void handlesOptionalVerboseDetail() {
        final LspLogTraceParams minimal = new LspLogTraceParams("message", null);
        final LspLogTraceParams full = new LspLogTraceParams("message", "detail");
        final LspLogTraceParams large = new LspLogTraceParams("x".repeat(1_000_000), "y".repeat(1_000_000));

        assertAll(
                () -> assertThat(Json.write(LspLogTraceParams.CODEC.encode(minimal)))
                        .isEqualTo("{\"message\":\"message\"}"),
                () -> assertThat(LspLogTraceParams.CODEC.decode(LspLogTraceParams.CODEC.encode(full)))
                        .isEqualTo(full),
                () -> assertThat(large.toString()).hasSizeLessThan(600),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspLogTraceParams(null, null))
                        .withMessage("message"));
    }
}
