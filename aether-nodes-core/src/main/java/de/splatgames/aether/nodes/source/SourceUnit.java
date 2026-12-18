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

import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Represents one immutable text unit in a source-map lineage.
 *
 * <p>A unit is a root, one occurrence of an included resource, an expansion result or synthetic tool text. Its
 * {@link #id()} is stable within {@link #map()} and is never reused. Unit objects have identity equality: one object is
 * allocated per id, and ids or units from distinct lineages must never be compared as if they shared a namespace.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=spans :
 * final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.calc", "1 + * 2"));
 * final Span star = unit.span(4, 5);
 * final String shown = star + " " + unit.map().text(star);
 * // "#0:4..5 *"
 * return shown;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Origins and depths</h2>
 * {@link #parent()} follows the directive, cause or call site that created the unit. Include depth counts included
 * origins while expansion depth counts consecutive expanded origins. Root and included units are editable; expanded and
 * synthetic units are derived. Virtual-layout expansions retain their length immediately and compute their immutable
 * text only when {@link #text()} is first called.
 *
 * <h2>Lifecycle and thread safety</h2>
 * Instances are immutable and thread-safe. Lazy text publication is synchronized by the owning map and never changes
 * the unit's identity, length or provenance. A unit object remains usable after a sweep removes it, although its map no
 * longer returns it from lookup methods. Materializing a removed virtual unit fails when a required origin has also
 * been removed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMap
 * @see SourceOrigin
 */
@Debug.Renderer(text = "toString()")
public final class SourceUnit {

    /**
     * Lineage that owns the unit identity.
     */
    @NotNull
    private final SourceMap map;

    /**
     * Stable lineage-local identity.
     */
    @NotNull
    private final SourceId id;

    /**
     * Display name retained for location rendering.
     */
    @NotNull
    private final String name;

    /**
     * Root or included resource identity, when one exists.
     */
    @Nullable
    private final ResourceId resource;

    /**
     * Provenance category and source references.
     */
    @NotNull
    private final SourceOrigin origin;

    /**
     * Immutable source contents, or {@code null} until a virtual-layout expansion is materialized.
     */
    @Nullable
    private volatile SourceText text;

    /**
     * Number of UTF-16 code units, retained independently from lazy text materialization.
     */
    private final int length;

    /**
     * Unit reached through the origin's primary source reference when it was live at registration.
     */
    @Nullable
    private final SourceUnit parent;

    /**
     * Reserved scratch parent that becomes resolvable only after its buffer is sealed.
     */
    @Nullable
    private final SourceId pendingParent;

    /**
     * Number of included origins on the current include chain.
     */
    private final int includeDepth;

    /**
     * Number of consecutive expanded origins ending at this unit.
     */
    private final int expansionDepth;

    /**
     * Stores map-validated unit data immediately before publication.
     *
     * @param map the owning lineage
     * @param id the stable lineage-local identity
     * @param name the display name
     * @param resource the optional root or included resource
     * @param origin the unit provenance
     * @param text the materialized text, or {@code null} for a deferred virtual expansion
     * @param length the validated UTF-16 length
     * @param parent the primary referenced unit, when one is already live
     * @param pendingParent a reserved scratch parent, when one is not live yet
     * @param includeDepth the validated include depth
     * @param expansionDepth the validated consecutive expansion depth
     */
    SourceUnit(@NotNull final SourceMap map, @NotNull final SourceId id, @NotNull final String name,
               @Nullable final ResourceId resource, @NotNull final SourceOrigin origin,
               @Nullable final SourceText text, final int length, @Nullable final SourceUnit parent,
               @Nullable final SourceId pendingParent, final int includeDepth, final int expansionDepth) {
        this.map = map;
        this.id = id;
        this.name = name;
        this.resource = resource;
        this.origin = origin;
        this.text = text;
        this.length = length;
        this.parent = parent;
        this.pendingParent = pendingParent;
        this.includeDepth = includeDepth;
        this.expansionDepth = expansionDepth;
    }

    /**
     * Creates a root unit in a new lineage with default limits.
     *
     * @param text the complete standalone source text
     * @return the sole root unit of a new source map
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws SourceLimitException if the default source limits cannot admit the text
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static SourceUnit standalone(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        return SourceMap.create().addRoot(text);
    }

    /**
     * Returns the stable identity within the owning lineage.
     *
     * @return the source id allocated when the unit was created
     */
    @NotNull
    @Contract(pure = true)
    public SourceId id() {
        return this.id;
    }

    /**
     * Returns the primitive lineage-local id index.
     *
     * @return the same index as {@code id().index()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int index() {
        return this.id.index();
    }

    /**
     * Returns the lineage that owns the unit.
     *
     * @return the source map that allocated {@link #id()}
     */
    @NotNull
    @Contract(pure = true)
    public SourceMap map() {
        return this.map;
    }

    /**
     * Returns the display name registered for the unit.
     *
     * @return the source-text name for roots, includes and synthetic units, or the expansion text's registered name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the external identity of a root or included resource.
     *
     * @return the given root or include resource, or {@code null} for expanded, synthetic or unresourced root units
     */
    @Nullable
    @Contract(pure = true)
    public ResourceId resource() {
        return this.resource;
    }

    /**
     * Returns the provenance record describing how the text was obtained.
     *
     * @return one of the closed {@link SourceOrigin} variants
     */
    @NotNull
    @Contract(pure = true)
    public SourceOrigin origin() {
        return this.origin;
    }

    /**
     * Returns the immutable source text, computing a virtual-layout expansion on first access.
     *
     * <p>Concurrent first callers observe the same {@link SourceText} instance. Computing virtual text walks origin
     * segments iteratively and publishes it, causing {@link #isMaterialized()} to become {@code true}. It does not
     * change the unit length, provenance or identity.
     *
     * @return the registered or lazily materialized source text
     * @throws IllegalStateException if a required origin unit was removed before lazy materialization
     */
    @NotNull
    public SourceText text() {
        SourceText result = this.text;
        if (result == null) {
            this.map.materialize(this);
            result = this.text;
        }
        return Objects.requireNonNull(result, "materialized text");
    }


    /**
     * Returns the currently published text without triggering materialization.
     *
     * @return the materialized text, or {@code null} while deferred
     */
    @Nullable
    SourceText materializedText() {
        return this.text;
    }

    /**
     * Publishes text computed under the owning map's materialization lock.
     *
     * @param materialized the complete text whose length must equal {@link #length()}
     * @throws NullPointerException if {@code materialized} is {@code null}
     * @throws IllegalArgumentException if its length differs from the registered length
     */
    void publishText(@NotNull final SourceText materialized) {
        Objects.requireNonNull(materialized, "materialized");
        if (materialized.length() != this.length) {
            throw new IllegalArgumentException(
                    "materialized text length " + materialized.length() + " differs from unit length " + this.length);
        }
        this.text = materialized;
    }

    /**
     * Returns the number of UTF-16 code units in the unit.
     *
     * @return the segment length for a deferred expansion, otherwise {@code text().length()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        return this.length;
    }

    /**
     * Reports whether {@link #text()} returns without computing expansion text.
     *
     * @return {@code false} only for a virtual-layout expansion whose text has not been computed yet
     */
    @Contract(pure = true)
    public boolean isMaterialized() {
        return this.text != null;
    }

    /**
     * Returns the unit referenced by the origin's primary site.
     *
     * <p>Included units use the directive unit, synthetic units the cause unit, and expanded units the call-site unit.
     * Roots and unanchored synthetic units have no parent. A primary reference in an unsealed scratch has no source
     * unit yet, so parent lookup returns {@code null} until that scratch buffer seals.
     *
     * @return the parent unit, or {@code null} when the origin has no primary source reference or its scratch parent
     *         remains unsealed
     */
    @Nullable
    @Contract(pure = true)
    public SourceUnit parent() {
        if (this.parent != null) {
            return this.parent;
        }
        return this.pendingParent == null ? null : this.map.findUnit(this.pendingParent);
    }

    /**
     * Returns the number of included origins on the parent chain.
     *
     * @return zero for a root or unanchored synthetic unit, otherwise a value no greater than the configured limit
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 4_096) int includeDepth() {
        return this.includeDepth;
    }

    /**
     * Returns the number of consecutive expanded origins ending at this unit.
     *
     * @return zero for every non-expanded unit, otherwise a value no greater than the configured limit
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 4_096) int expansionDepth() {
        return this.expansionDepth;
    }

    /**
     * Reports whether edits can be applied directly to the unit text.
     *
     * @return {@code true} for root and included units; {@code false} for expanded and synthetic units
     */
    @Contract(pure = true)
    public boolean isEditable() {
        return this.origin instanceof SourceOrigin.Root || this.origin instanceof SourceOrigin.Included;
    }

    /**
     * Returns the segment table of an expanded unit.
     *
     * @return the expanded origin's segment map, or {@code null} for every other origin
     */
    @Nullable
    @Contract(pure = true)
    public SegmentMap segments() {
        return this.origin instanceof final SourceOrigin.Expanded expanded ? expanded.segments() : null;
    }

    /**
     * Returns a span covering the complete unit text.
     *
     * @return a new span {@code [0, length())} in this unit
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Span span() {
        return Span.of(this.id, 0, this.length);
    }

    /**
     * Creates a bounds-checked span inside the unit text.
     *
     * @param start the inclusive UTF-16 offset
     * @param end the exclusive UTF-16 offset
     * @return a new span in this unit
     * @throws IndexOutOfBoundsException if the endpoints do not satisfy {@code 0 <= start <= end <= length()}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public Span span(@Range(from = 0, to = Integer.MAX_VALUE) final int start,
                     @Range(from = 0, to = Integer.MAX_VALUE) final int end) {
        Objects.checkFromToIndex(start, end, this.length);
        return Span.of(this.id, start, end);
    }

    /**
     * Returns a bounded summary containing identity, origin kind, display name and length but not source contents.
     *
     * @return a summary such as {@code #3 included conf/net.mcfg (812 chars)}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final String kind = switch (this.origin) {
            case SourceOrigin.Root _ -> "root";
            case SourceOrigin.Included _ -> "included";
            case SourceOrigin.Expanded _ -> "expanded";
            case SourceOrigin.Synthetic _ -> "synthetic";
        };
        return this.id + " " + kind + " " + this.name + " (" + this.length + " chars)";
    }
}
