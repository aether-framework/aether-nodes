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

package de.splatgames.aether.nodes.ide.diagnostics;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable diagnostics mapped to host-local ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileDiagnosticTest {

    @Test
    @DisplayName("copies related locations and compares every component")
    void copiesAndCompares() {
        final FileId file = new FileId(1);
        final TextRange range = TextRange.of(2, 4);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();
        final RelatedLocation related = new RelatedLocation(
                new FileRange(new FileId(2), TextRange.of(5, 6)), "secondary");
        final List<RelatedLocation> input = new ArrayList<>(List.of(related));
        final FileDiagnostic mapped = new FileDiagnostic(file, range, diagnostic, input);
        input.clear();
        final FileDiagnostic equal = new FileDiagnostic(file, range, diagnostic, List.of(related));

        assertThat(mapped.related()).containsExactly(related);
        assertThat(mapped).isEqualTo(equal).hasSameHashCodeAs(equal);
        assertThat(mapped).isNotEqualTo(new FileDiagnostic(new FileId(3), range, diagnostic, List.of(related)));
        assertThat(mapped.includedFrom()).isEmpty();
        assertThat(mapped.toString()).isEqualTo(
                "FileDiagnostic[file=1, range=[2, 4), severity=WARNING, related=1, includedFrom=0]");
        assertThatThrownBy(() -> mapped.related().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("copies include directives and includes them in equality and hashing")
    void copiesIncludeDirectives() {
        final FileId file = new FileId(1);
        final TextRange range = TextRange.of(2, 4);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();
        final FileRange directive = new FileRange(new FileId(2), TextRange.of(5, 6));
        final List<FileRange> input = new ArrayList<>(List.of(directive));
        final FileDiagnostic mapped = new FileDiagnostic(file, range, diagnostic, List.of(), input);
        input.clear();
        final FileDiagnostic withoutInclude = new FileDiagnostic(file, range, diagnostic, List.of());

        assertThat(mapped.includedFrom()).containsExactly(directive);
        assertThat(mapped).isNotEqualTo(withoutInclude);
        assertThat(mapped.hashCode()).isNotEqualTo(withoutInclude.hashCode());
        assertThat(mapped.toString()).isEqualTo(
                "FileDiagnostic[file=1, range=[2, 4), severity=WARNING, related=0, includedFrom=1]");
        assertThatThrownBy(() -> mapped.includedFrom().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("rejects null components and location elements")
    void rejectsNulls() {
        final FileId file = new FileId(1);
        final TextRange range = TextRange.of(2, 4);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();
        final List<RelatedLocation> related = new ArrayList<>();
        related.add(null);
        final List<FileRange> includedFrom = new ArrayList<>();
        includedFrom.add(null);

        assertThatNullPointerException().isThrownBy(() -> new FileDiagnostic(null, range, diagnostic, List.of()))
                .withMessage("file");
        assertThatNullPointerException().isThrownBy(() -> new FileDiagnostic(file, null, diagnostic, List.of()))
                .withMessage("range");
        assertThatNullPointerException().isThrownBy(() -> new FileDiagnostic(file, range, null, List.of()))
                .withMessage("diagnostic");
        assertThatNullPointerException().isThrownBy(() -> new FileDiagnostic(file, range, diagnostic, null))
                .withMessage("related");
        assertThatNullPointerException().isThrownBy(() -> new FileDiagnostic(file, range, diagnostic, related));
        assertThatNullPointerException().isThrownBy(
                () -> new FileDiagnostic(file, range, diagnostic, List.of(), null))
                .withMessage("includedFrom");
        assertThatNullPointerException().isThrownBy(
                () -> new FileDiagnostic(file, range, diagnostic, List.of(), includedFrom));
    }
}
