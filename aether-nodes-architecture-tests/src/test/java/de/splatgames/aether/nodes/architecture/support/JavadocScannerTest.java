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

import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.TextTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.util.TreePathScanner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies structured JavaDoc prose, text and link extraction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavadocScannerTest {

    /**
     * Test-owned repository directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("prose excludes code, snippets and preformatted regions while retaining link labels")
    void extractsNaturalLanguageProse() {
        final ScanResult result = scan("""
                /**
                 * Visible {@code we} <pre>we</pre> {@snippet file="we.java"}
                 * {@link A our label} remains.
                 */
                final class A { }
                """);

        assertThat(String.join("", result.prose())).contains("Visible", "our label", "remains")
                .doesNotContain("we.java");
        assertThat(result.prose()).noneMatch("we"::equals);
    }

    @Test
    @DisplayName("self-closing preformatted tags do not suppress following sibling prose")
    void keepsProseAfterSelfClosingPreformattedTag() {
        final ScanResult result = scan("""
                /** Summary <code/> We remain visible. */
                final class A { }
                """);

        assertThat(String.join("", result.prose())).contains("We remain visible.");
    }

    @Test
    @DisplayName("an unclosed preformatted tag does not suppress a following block-tag description")
    void keepsProseInLaterSiblingListAfterUnclosedPreformattedTag() {
        final ScanResult result = scan("""
                /**
                 * Summary. <pre>hidden
                 * @param value We remain visible.
                 */
                final class A { }
                """);

        assertThat(String.join("", result.prose())).contains("We remain visible.");
    }

    @Test
    @DisplayName("a preformatted region remains active until its matching end tag")
    void keepsPreformattedRegionOpenAcrossMismatchedEndTag() {
        final ScanResult result = scan("""
                /** Summary <pre>hidden</code> still hidden</pre> visible. */
                final class A { }
                """);

        assertThat(String.join("", result.prose())).contains("visible.").doesNotContain("still hidden");
    }

    @Test
    @DisplayName("all text includes code literal bodies")
    void includesCodeText() {
        final ScanResult result = scan("""
                /** Summary {@code AN0001}. */
                final class A { }
                """);

        assertThat(result.allText()).contains("AN0001");
    }

    @Test
    @DisplayName("links include inline link forms and reference see tags only")
    void extractsReferences() {
        final ScanResult result = scan("""
                /**
                 * Summary {@link A} and {@linkplain java.util.List label}.
                 * @see java.util.Map
                 * @see "plain text"
                 */
                final class A { }
                """);

        assertThat(result.links()).containsExactly("A", "java.util.List", "java.util.Map");
    }

    /**
     * Extracts scanner results for one documented synthetic type.
     *
     * @param declaration source declaration to parse
     * @return prose, all-text and link results from the declaration comment
     */
    @NotNull
    private ScanResult scan(@NotNull final String declaration) {
        final Repository repository = SyntheticRepository.in(this.directory)
                .module("aether-nodes-core")
                .file("aether-nodes-core/src/main/java/p/A.java", "package p;\n" + declaration)
                .build();
        final List<ScanResult> results = new ArrayList<>();
        JavaSources.forEach(repository, (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) -> new TreePathScanner<Void, Void>() {
                    /* Extracts the first documented type inside the callback lifetime. */
                    @Override
                    @Nullable
                    public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                        if (results.isEmpty()) {
                            final DocCommentTree comment = source.docComment(this.getCurrentPath());
                            if (comment != null) {
                                final List<String> prose = JavadocScanner.prose(comment).stream()
                                        .map(JavadocScanner.Prose::text).toList();
                                final List<String> allText = JavadocScanner.allText(comment).stream()
                                        .filter(TextTree.class::isInstance)
                                        .map(TextTree.class::cast)
                                        .map(TextTree::getBody)
                                        .toList();
                                final List<String> links = JavadocScanner.links(comment).stream()
                                        .map((@NotNull final var link) -> link.getSignature()).toList();
                                results.add(new ScanResult(prose, allText, links));
                            }
                        }
                        return super.visitClass(node, unused);
                    }
                }.scan(source.unit(), null));
        assertThat(results).hasSize(1);
        return results.getFirst();
    }

    /**
     * Retains extracted strings after compiler-owned JavaDoc trees leave callback scope.
     *
     * @param prose natural-language text bodies
     * @param allText every text body
     * @param links reference signatures
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ScanResult(@NotNull List<String> prose, @NotNull List<String> allText,
                              @NotNull List<String> links) {
    }
}
