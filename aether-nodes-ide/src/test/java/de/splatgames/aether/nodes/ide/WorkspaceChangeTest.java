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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable ordered workspace changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorkspaceChangeTest {

    @Test
    @DisplayName("builds an immutable empty change")
    void buildsEmptyChange() {
        final WorkspaceChange change = WorkspaceChange.builder().build();

        assertThat(change.isEmpty()).isTrue();
        assertThat(change.operations()).isEmpty();
        assertThat(change.toString()).isEqualTo("WorkspaceChange[operations=0]");
        assertThatThrownBy(() -> change.operations().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("copies replacements and preserves operation order")
    void copiesReplacementsInOrder() {
        final VfsPath path = VfsPath.of("mem:///a.tiny");
        final TextReplacement replacement = new TextReplacement(TextRange.of(0, 1), "b");
        final List<TextReplacement> replacements = new ArrayList<>(List.of(replacement));
        final IdeSettings settings = IdeSettings.of(java.util.Map.of("parser.strict", "true"));
        final WorkspaceChange change = WorkspaceChange.builder()
                .setOverlay(path, "b", replacements)
                .diskChanged(path)
                .settings(settings)
                .removeOverlay(path)
                .build();
        replacements.clear();

        assertThat(change.operations()).containsExactly(
                new WorkspaceChange.SetOverlay(path, "b", List.of(replacement)),
                new WorkspaceChange.DiskChanged(path),
                new WorkspaceChange.SettingsChange(settings),
                new WorkspaceChange.RemoveOverlay(path));
        final WorkspaceChange.SetOverlay set = (WorkspaceChange.SetOverlay) change.operations().getFirst();
        assertThat(set.applied()).containsExactly(replacement);
        assertThatThrownBy(() -> set.applied().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(change.toString()).isEqualTo("WorkspaceChange[operations=4]");
    }

    @Test
    @DisplayName("takes independent snapshots when a builder is reused")
    void reusesBuilder() {
        final VfsPath path = VfsPath.of("mem:///a.tiny");
        final WorkspaceChange.Builder builder = WorkspaceChange.builder().diskChanged(path);
        final WorkspaceChange first = builder.build();
        final WorkspaceChange second = builder.removeOverlay(path).build();

        assertThat(first.operations()).containsExactly(new WorkspaceChange.DiskChanged(path));
        assertThat(second.operations()).containsExactly(
                new WorkspaceChange.DiskChanged(path), new WorkspaceChange.RemoveOverlay(path));
    }

    @Test
    @DisplayName("folders end in one slash, keep their order and occur once, and an opaque path stays as it is")
    void normalizesFolders() {
        final List<VfsPath> folders = new ArrayList<>(List.of(
                VfsPath.of("file:///b"), VfsPath.of("file:///a/"), VfsPath.of("file:///b/"), VfsPath.of("file:///"),
                VfsPath.of("untitled:x"), VfsPath.of("mem:")));
        final WorkspaceChange change = WorkspaceChange.builder().folders(folders).build();
        folders.clear();

        assertThat(change.operations()).containsExactly(new WorkspaceChange.FoldersChange(List.of(
                VfsPath.of("file:///b/"), VfsPath.of("file:///a/"), VfsPath.of("file:///"),
                VfsPath.of("untitled:x"), VfsPath.of("mem:"))));
    }

    @Test
    @DisplayName("a folder whose URI has a query or fragment is left out, because no file path starts with it")
    void leavesOutFoldersWithQuery() {
        final WorkspaceChange change = WorkspaceChange.builder().folders(List.of(
                VfsPath.of("vscode-vfs://github/a/b?ref=1"), VfsPath.of("vscode-vfs://github/a/b/?ref=1"),
                VfsPath.of("vscode-vfs://github/a/b#x"), VfsPath.of("vscode-vfs://github/a/b?path=/"),
                VfsPath.of("vscode-vfs://github/a/b"), VfsPath.of("file:///what?/c#"))).build();

        assertThat(change.operations()).containsExactly(new WorkspaceChange.FoldersChange(List.of(
                VfsPath.of("vscode-vfs://github/a/b/"), VfsPath.of("file:///what?/c#/"))));
    }

    @Test
    @DisplayName("rejects null builder arguments and replacement elements")
    void rejectsNulls() {
        final VfsPath path = VfsPath.of("mem:///a.tiny");
        final List<TextReplacement> nullElement = new ArrayList<>();
        nullElement.add(null);
        final List<VfsPath> nullFolder = new ArrayList<>();
        nullFolder.add(null);

        assertThatNullPointerException()
                .isThrownBy(() -> WorkspaceChange.builder().setOverlay(null, "", List.of()))
                .withMessage("path");
        assertThatNullPointerException()
                .isThrownBy(() -> WorkspaceChange.builder().setOverlay(path, null, List.of()))
                .withMessage("text");
        assertThatNullPointerException()
                .isThrownBy(() -> WorkspaceChange.builder().setOverlay(path, "", null))
                .withMessage("applied");
        assertThatNullPointerException()
                .isThrownBy(() -> WorkspaceChange.builder().setOverlay(path, "", nullElement));
        assertThatNullPointerException().isThrownBy(() -> WorkspaceChange.builder().removeOverlay(null))
                .withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> WorkspaceChange.builder().diskChanged(null))
                .withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> WorkspaceChange.builder().settings(null))
                .withMessage("settings");
        assertThatNullPointerException().isThrownBy(() -> WorkspaceChange.builder().folders(null))
                .withMessage("folders");
        assertThatNullPointerException().isThrownBy(() -> WorkspaceChange.builder().folders(nullFolder))
                .withMessage("folder");
    }
}
