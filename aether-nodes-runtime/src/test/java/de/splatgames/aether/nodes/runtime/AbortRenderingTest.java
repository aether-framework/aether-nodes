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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins the complete human rendering of a call-depth abort with guest frames.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AbortRenderingTest {

    @Test
    @DisplayName("call-depth diagnostics render one in-prefix per guest frame")
    void rendersCallDepthAbort() throws IOException {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of(
                "fib.calc", "fn f(n) = f(n + 1)\nf(0)\n"));
        final GuestCallSite outer = new GuestCallSite("f", unit.span(19, 23));
        final GuestCallSite recursive = new GuestCallSite("f", unit.span(10, 18));
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxCallDepth(3))
                .build();
        context.enterCall(outer);
        context.enterCall(recursive);
        context.enterCall(recursive);
        final CallDepthExceeded abort = assertThrows(
                CallDepthExceeded.class, () -> context.enterCall(recursive));
        final StringBuilder rendered = new StringBuilder();
        HumanRenderer.forTesting().render(abort.toDiagnostic(), sources, rendered);

        assertThat(rendered.toString()).isEqualTo("""
                error[AN0651]: evaluation exceeded the call depth limit of 3
                 --> fib.calc:1:11
                  |
                1 | fn f(n) = f(n + 1)
                  |           ^^^^^^^^
                  |
                  | = note: in `f` at fib.calc:1:11
                  | = note: in `f` at fib.calc:1:11
                  | = note: in `f` at fib.calc:1:11
                  | = note: in `<main>` at fib.calc:2:1

                """);
    }
}
