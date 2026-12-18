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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Describes where a source unit's text came from.
 *
 * <p>The permitted set is closed forever: no implementation is ever added. A root contains user-supplied text; an
 * included unit was pulled in by a directive; an expanded unit was produced by a macro, substitution, transform or
 * preprocessing run; and a synthetic unit was produced directly by a tool.
 *
 * <h2>Usage</h2>
 * Exhaustive pattern matching distinguishes all origin forms.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=origins :
 * return switch (unit.origin()) {
 *     case SourceOrigin.Root _ -> "root";
 *     case SourceOrigin.Included included -> "included at " + included.directive();
 *     case SourceOrigin.Expanded expanded -> "expansion of " + expanded.name();
 *     case SourceOrigin.Synthetic synthetic -> synthetic.description();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Every permitted record is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceUnit#origin()
 */
public sealed interface SourceOrigin permits SourceOrigin.Root, SourceOrigin.Included, SourceOrigin.Expanded,
        SourceOrigin.Synthetic {

    /**
     * Identifies text supplied as a lineage root by the user or host.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SourceMap#addRoot(SourceText)
     */
    record Root() implements SourceOrigin {

        /**
         * Creates the unique structural root-origin value.
         */
        public Root {
        }
    }

    /**
     * Identifies text pulled in by a directive in another source unit.
     *
     * <p>Two inclusions of the same resource at different directive sites remain distinct source units.
     *
     * @param directive the include directive span in the parent unit
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SourceMap#addIncluded(Span, SourceText, ResourceId)
     */
    record Included(@NotNull Span directive) implements SourceOrigin {

        /**
         * Validates and creates an included origin.
         *
         * @throws NullPointerException if {@code directive} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Included {
            Objects.requireNonNull(directive, "directive");
        }
    }

    /**
     * Identifies text produced by an expansion operation.
     *
     * <p>The call site locates the invocation in a lower unit. The optional definition site locates a macro definition;
     * the display name and kind identify the operation. Hygiene, layout and provenance detail describe its semantics,
     * while the segment table maps output ranges to spellings, anchors and resolution overrides.
     *
     * @param callSite the invocation or transformed host span
     * @param definitionSite the optional definition-body span
     * @param name the expansion's display name
     * @param kind the operation that produced the unit
     * @param hygiene the name-resolution transparency
     * @param layout how text is represented
     * @param detail how nested provenance is retained
     * @param segments the complete output segment table
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SegmentMap
     */
    record Expanded(@NotNull Span callSite,
                    @Nullable Span definitionSite,
                    @NotNull String name,
                    @NotNull ExpansionKind kind,
                    @NotNull HygieneMode hygiene,
                    @NotNull ExpansionLayout layout,
                    @NotNull ProvenanceDetail detail,
                    @NotNull SegmentMap segments) implements SourceOrigin {

        /**
         * Validates and creates an expanded origin without consulting a source map.
         *
         * <p>{@link SourceMap} validates all spans and table lengths when registering the unit.
         *
         * @throws NullPointerException if any non-null component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Expanded {
            Objects.requireNonNull(callSite, "callSite");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(hygiene, "hygiene");
            Objects.requireNonNull(layout, "layout");
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(segments, "segments");
        }
    }

    /**
     * Identifies text produced directly by a tool rather than copied or expanded.
     *
     * @param description the user-facing reason for the synthetic text
     * @param cause the optional source span that caused its creation
     * @author Erik Pförtner
     * @since 0.1.0
     * @see SourceMap#addSynthetic(SourceText, String, Span)
     */
    record Synthetic(@NotNull String description, @Nullable Span cause) implements SourceOrigin {

        /**
         * Validates and creates a synthetic origin.
         *
         * @throws NullPointerException if {@code description} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Synthetic {
            Objects.requireNonNull(description, "description");
        }
    }
}
