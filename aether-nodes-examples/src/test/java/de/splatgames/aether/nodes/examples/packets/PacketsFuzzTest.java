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

package de.splatgames.aether.nodes.examples.packets;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Replays and fuzzes packet compilation invariants over bounded arbitrary text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PacketsFuzzTest {

    @FuzzTest
    @DisplayName("all bounded packet strings return consistent outputs, spans and rendering")
    void compileNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        if (text.length() > 4_096) {
            return;
        }
        final PacketCompiler.Compilation compilation = PacketCompiler.compile(
                "handshake.packets", text, "generated.packets");
        final boolean hasErrors = compilation.diagnostics().hasErrors();
        assertEquals(hasErrors, compilation.java() == null);
        assertEquals(hasErrors, compilation.smap() == null);
        assertEquals(hasErrors, compilation.javaPath() == null);
        for (final Diagnostic diagnostic : compilation.diagnostics()) {
            final Span span = diagnostic.anchorSpan();
            assertTrue(span.start() >= 0);
            assertTrue(span.end() >= span.start());
            assertTrue(span.end() <= text.length());
        }
        final String rendered = compilation.render();
        assertTrue(rendered.isEmpty() || rendered.endsWith("\n"));
        if (compilation.java() != null) {
            assertTrue(compilation.java().startsWith("package generated.packets;"));
        }
    }
}
