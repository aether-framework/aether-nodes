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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.source.IncludeFrame;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimit;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Supplies complete source-lineage examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SourceMapSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private SourceMapSnippets() {
    }

    /**
     * Builds one root and one included unit while demonstrating interning and include ancestry.
     *
     * @return {@code #0 #0 #1 included net.cfg (10 chars) 1}
     */
    @NotNull
    public static String lineage() {
        // @formatter:off
        // @start region="lineage"
        final SourceMap sources = SourceMap.create();
        final ResourceId app = ResourceId.parse("file:///project/app.cfg");
        final SourceUnit first = sources.addRoot(
                SourceText.of("app.cfg", "@include \"net.cfg\"\n"), app);
        final SourceUnit again = sources.addRoot(
                SourceText.of("app.cfg", "@include \"net.cfg\"\n"), app);
        final SourceUnit net = sources.addIncluded(
                first.span(0, 18),
                SourceText.of("net.cfg", "port = 80\n"),
                Objects.requireNonNull(app.resolve("net.cfg")));
        final List<IncludeFrame> frames = sources.includeStack(net.id());
        // "#0 #0 #1 included net.cfg (10 chars) 1"
        return first.id() + " " + again.id() + " " + net + " " + frames.size();
        // @end
        // @formatter:on
    }

    /**
     * Creates a standalone unit and extracts the character identified by a span.
     *
     * @return {@code #0:4..5 *}
     */
    @NotNull
    public static String spans() {
        // @formatter:off
        // @start region="spans"
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.calc", "1 + * 2"));
        final Span star = unit.span(4, 5);
        final String shown = star + " " + unit.map().text(star);
        // "#0:4..5 *"
        return shown;
        // @end
        // @formatter:on
    }

    /**
     * Resolves and inspects decoded canonical resource identities.
     *
     * @return three strings describing the resolved resource, parent and display name
     */
    @NotNull
    public static @Unmodifiable List<String> resourceIds() {
        // @formatter:off
        // @start region="resourceIds"
        final ResourceId app = ResourceId.parse("file:///project/conf/app.cfg");
        final List<String> identities = List.of(
                Objects.requireNonNull(app.resolve("../shared/net.cfg")).canonical(),
                Objects.requireNonNull(app.parent()).canonical(),
                app.displayName());
        // ["file:///project/shared/net.cfg", "file:///project/conf/", "app.cfg"]
        return identities;
        // @end
        // @formatter:on
    }

    /**
     * Catches a finite source limit without observing a partial addition.
     *
     * @return {@link SourceLimit#UNITS}
     * @throws IllegalStateException if the configured limit is unexpectedly not enforced
     */
    @NotNull
    public static SourceLimit limits() {
        // @formatter:off
        // @start region="limits"
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
        sources.addRoot(SourceText.of("a", "1"));
        try {
            sources.addRoot(SourceText.of("b", "2"));
        } catch (final SourceLimitException exception) {
            return exception.limit();
        }
        throw new IllegalStateException("the configured source limit was not enforced");
        // @end
        // @formatter:on
    }

    /**
     * Describes any member of the closed source-origin hierarchy.
     *
     * @param unit the source unit whose origin to describe
     * @return a concise origin description
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    public static String describe(@NotNull final SourceUnit unit) {
        Objects.requireNonNull(unit, "unit");
        // @formatter:off
        // @start region="origins"
        return switch (unit.origin()) {
            case SourceOrigin.Root _ -> "root";
            case SourceOrigin.Included included -> "included at " + included.directive();
            case SourceOrigin.Expanded expanded -> "expansion of " + expanded.name();
            case SourceOrigin.Synthetic synthetic -> synthetic.description();
        };
        // @end
        // @formatter:on
    }

    /**
     * Applies the exhaustive origin description to an included unit.
     *
     * @return {@code included at #0:0..18}
     */
    @NotNull
    public static String originsExample() {
        final SourceMap sources = SourceMap.create();
        final ResourceId app = ResourceId.parse("file:///project/app.cfg");
        final SourceUnit root = sources.addRoot(
                SourceText.of("app.cfg", "@include \"net.cfg\"\n"), app);
        final SourceUnit net = sources.addIncluded(
                root.span(0, 18),
                SourceText.of("net.cfg", "port = 80\n"),
                Objects.requireNonNull(app.resolve("net.cfg")));
        return describe(net);
    }

    /**
     * Uses identity comparison for the no-hygiene fast path.
     *
     * @param hygiene the language's hygiene normalization hook
     * @param context the syntax context to normalize
     * @param namespace the language-defined namespace
     * @return the root context for {@link Hygiene#NONE}, otherwise the hook result
     * @throws NullPointerException if {@code hygiene} or {@code namespace} is {@code null}
     */
    @SuppressWarnings("ReferenceEquality")
    public static int bindingContext(@NotNull final Hygiene hygiene, final int context,
                                     @NotNull final Object namespace) {
        Objects.requireNonNull(hygiene, "hygiene");
        Objects.requireNonNull(namespace, "namespace");
        // @formatter:off
        // @start region="hygiene"
        return hygiene == Hygiene.NONE ? SyntaxContext.ROOT : hygiene.normalize(context, namespace);
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates both no-hygiene and exact-context normalization.
     *
     * @return the values {@code [0, 7]}
     */
    @NotNull
    public static int[] hygieneExample() {
        final Hygiene exact = (final int context, @NotNull final Object namespace) -> context;
        return new int[]{
                bindingContext(Hygiene.NONE, 7, "value"),
                bindingContext(exact, 7, "value")
        };
    }

    /**
     * Removes one superseded root and one explicitly rejected root.
     *
     * @return the removed-unit count {@code 2}
     */
    public static int sweep() {
        // @formatter:off
        // @start region="sweep"
        final SourceMap sources = SourceMap.create();
        final ResourceId a = ResourceId.parse("file:///p/a.cfg");
        final ResourceId b = ResourceId.parse("file:///p/b.cfg");
        sources.addRoot(SourceText.of("a.cfg", "one"), a);
        sources.addRoot(SourceText.of("b.cfg", "two"), b);
        sources.addRoot(SourceText.of("a.cfg", "changed"), a);
        return sources.sweep((final SourceUnit root) -> !root.name().equals("b.cfg"));
        // @end
        // @formatter:on
    }
}
