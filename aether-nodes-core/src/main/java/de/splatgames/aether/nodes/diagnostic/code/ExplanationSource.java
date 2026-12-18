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

package de.splatgames.aether.nodes.diagnostic.code;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Finds optional Markdown explanations for diagnostic codes.
 *
 * <p>An implementation may read a bounded resource and may therefore block. Resource-based implementations can reject
 * malformed or oversized content with {@link IllegalStateException}. {@link #none()} supplies a deterministic source
 * for spaces that carry no explanations. Implementations define their own thread-safety policy.
 *
 * <h2>Resource layout</h2>
 * {@link #resourcePath(DiagnosticCode)} maps numeric ids to
 * {@code META-INF/aether-nodes/explain/<PREFIX>/<PREFIX####>.md}. For example, {@code MC2004} maps to
 * {@code META-INF/aether-nodes/explain/MC/MC2004.md}. Identifier ids use the namespace as the directory and the part
 * after the colon as the file name, so {@code zz-kit:BAD_PORT} maps to
 * {@code META-INF/aether-nodes/explain/zz-kit/BAD_PORT.md}. Paths are relative and never begin with a slash.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=explainCode :
 * final DiagnosticCode code = ConfigCodes.INVALID_PORT;
 * final String markdown = code.space().explanation(code);
 * return markdown == null ? "no explanation" : markdown.lines().findFirst().orElse("");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExplanationRequirement
 * @see CodeSpace.Builder#explanations(ExplanationSource)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface ExplanationSource {

    /**
     * Finds Markdown content for a code.
     *
     * @param code the code whose explanation is requested
     * @return Markdown text, or {@code null} when no explanation exists
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws IllegalStateException if a backing resource is malformed or exceeds its implementation limit
     */
    @Nullable
    @Blocking
    String find(@NotNull final DiagnosticCode code);

    /**
     * Returns the shared class-path resource source.
     *
     * <p>Each lookup reads at most 65,537 bytes, decodes strict UTF-8 and returns the decoded text verbatim. A missing
     * resource returns {@code null}; an empty resource returns an empty string. Malformed UTF-8 and content longer than
     * 65,536 bytes cause {@link IllegalStateException}. A byte-order mark and line endings are not removed or changed.
     * The shared source is stateless and thread-safe.
     *
     * <p>For a class in an unnamed module, the class loader searches its class-path entries and the first matching path
     * wins. For a class in a named module, the lookup is local to that module. An enum constant with a class body uses
     * an anonymous subclass but still resolves the resource. A code produced by {@link CodeSpace#declare} uses a
     * framework class, so a runtime-declaring space supplies its own source through
     * {@link CodeSpace.Builder#explanations(ExplanationSource)} when its explanations live elsewhere.
     *
     * @return the shared class-path source
     */
    @NotNull
    @Contract(pure = true)
    static ExplanationSource classpath() {
        return ClasspathExplanations.INSTANCE;
    }

    /**
     * Derives the relative class-path resource path for an accepted code id.
     *
     * <p>The method validates the id against the code's own space before building the path. This validation prevents
     * separators and traversal components from entering a resource path.
     *
     * @param code the code whose explanation path is requested
     * @return the relative path below {@code META-INF/aether-nodes/explain}
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws IllegalArgumentException if the code's space does not accept its id
     */
    @NotNull
    @Contract(pure = true)
    static String resourcePath(@NotNull final DiagnosticCode code) {
        Objects.requireNonNull(code, "code");
        final CodeSpace space = code.space();
        final String id = code.id();
        if (!space.accepts(id)) {
            throw new IllegalArgumentException("code " + id + " does not belong to space " + space.key());
        }
        final String fileName = space.form() == CodeForm.NUMERIC
                ? id
                : id.substring(space.key().length() + 1);
        return "META-INF/aether-nodes/explain/" + space.key() + "/" + fileName + ".md";
    }

    /**
     * Returns the shared source that never finds an explanation.
     *
     * @return the shared no-explanations source
     */
    @NotNull
    @Contract(pure = true)
    static ExplanationSource none() {
        return NoExplanations.INSTANCE;
    }
}
