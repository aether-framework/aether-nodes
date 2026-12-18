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

package de.splatgames.aether.nodes.testkit.diagnostic;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises fix application against bounded arbitrary edit sets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixApplierFuzzTest {

    @FuzzTest
    @DisplayName("accepted fixes are deterministic and preserve the length equation")
    void applyNeverCorrupts(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeString(1_024);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", text));
        final int count = data.consumeInt(0, 8);
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            final int first = data.consumeInt(0, text.length());
            final int second = data.consumeInt(0, text.length());
            final int start = Math.min(first, second);
            final int end = Math.max(first, second);
            final String replacement = "x" + data.consumeString(32);
            final Suggestion suggestion = Suggestion.of(Message.text("fix"), Applicability.MACHINE_APPLICABLE,
                    List.of(new TextEdit(unit.span(start, end), replacement)));
            diagnostics.add(Diagnostic.builder(Severity.ERROR, Message.text("failure"))
                    .suggest(suggestion).build());
        }
        final DiagnosticList list = DiagnosticList.of(diagnostics);

        final FixResult first = FixApplier.applyMachineApplicable(list, sources);
        final FixResult second = FixApplier.applyMachineApplicable(list, sources);
        final String result = first.texts().getOrDefault(unit.id(), text);
        long expectedLength = text.length();
        for (final Suggestion suggestion : first.applied()) {
            for (final TextEdit edit : suggestion.edits()) {
                expectedLength += (long) edit.replacement().length() - edit.span().length();
            }
        }

        assertThat(result).hasSize((int) expectedLength);
        assertThat(second.texts().getOrDefault(unit.id(), text)).isEqualTo(result);
        assertThat(second.applied()).isEqualTo(first.applied());
        assertThat(second.skipped()).isEqualTo(first.skipped());
    }
}
