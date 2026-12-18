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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies exclusive workspace and external document-link targets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentLinkTest {

    @Test
    @DisplayName("accepts exactly one canonical or absolute target")
    void acceptsOneTarget() {
        final DocumentLink workspace = new DocumentLink(
                TextRange.of(0, 4), VfsPath.of("mem:///target.st"), null, "target");
        final DocumentLink external = new DocumentLink(
                TextRange.of(5, 8), null, "https://example.org/a", null);

        assertThat(workspace.target()).isEqualTo(VfsPath.of("mem:///target.st"));
        assertThat(external.externalUri()).isEqualTo("https://example.org/a");
    }

    @Test
    @DisplayName("rejects missing, ambiguous, relative and malformed targets")
    void rejectsInvalidTargets() {
        final TextRange range = TextRange.of(0, 1);
        final VfsPath path = VfsPath.of("mem:///target.st");

        assertThatNullPointerException().isThrownBy(() -> new DocumentLink(null, path, null, null))
                .withMessage("range");
        assertThatIllegalArgumentException().isThrownBy(() -> new DocumentLink(range, null, null, null))
                .withMessageContaining("exactly one");
        assertThatIllegalArgumentException().isThrownBy(() ->
                new DocumentLink(range, path, "https://example.org", null)).withMessageContaining("exactly one");
        assertThatIllegalArgumentException().isThrownBy(() -> new DocumentLink(range, null, "docs/a.md", null))
                .withMessageContaining("absolute");
        assertThatIllegalArgumentException().isThrownBy(() -> new DocumentLink(range, null, "http://[", null))
                .withMessageContaining("invalid external URI");
    }
}
