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

package de.splatgames.aether.nodes.kit.config.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.KitConfigCodes;
import de.splatgames.aether.nodes.kit.config.merge.MergeContext;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Accumulates list contributions while enforcing one leaf's element limit.
 *
 * <p>A list contribution is copied element by element with its original sites. Any other value, including an unknown
 * effective value, becomes one element whose site is the contributing definition's value site. A whole initial list is
 * retained without a limit because it was supplied whole. The first later element beyond the limit reports {@code
 * AN1027}; every further element is dropped without another diagnostic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ListBuilder {

    /**
     * Context that supplies the path, limit, and collector.
     */
    @NotNull
    private final MergeContext context;

    /**
     * Retained elements in contribution order.
     */
    @NotNull
    private final List<ListValue.Element> elements = new ArrayList<>();

    /**
     * Whether the over-limit diagnostic has already been emitted.
     */
    private boolean reported;

    /**
     * Creates an empty accumulator for one merge call.
     *
     * @param context the active merge context
     * @throws NullPointerException if {@code context} is {@code null}
     */
    ListBuilder(@NotNull final MergeContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Adds one scalar or every element of one list contribution.
     *
     * @param definition the definition carrying the contribution
     * @param value the candidate's effective value
     * @throws NullPointerException if an argument is {@code null}
     */
    void append(@NotNull final Definition definition, @NotNull final ConfigValue value) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(value, "value");
        if (value instanceof final ListValue list) {
            for (final ListValue.Element element : list.elements()) {
                if (!this.add(definition, element)) {
                    return;
                }
            }
        } else {
            this.add(definition, new ListValue.Element(value, definition.valueSite()));
        }
    }

    /**
     * Seeds the accumulator with one whole list without applying the accumulation limit.
     *
     * <p>A list supplied whole is valid at any size. Subsequent contributions use {@link #append(Definition,
     * ConfigValue)} and are constrained by the active list-element limit.
     *
     * @param definition the definition carrying the whole list
     * @param value the effective list value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is not a list
     */
    void seedWholeList(@NotNull final Definition definition, @NotNull final ConfigValue value) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(value, "value");
        if (!(value instanceof final ListValue list)) {
            throw new IllegalArgumentException("whole list seed must be a list");
        }
        this.elements.addAll(list.elements());
    }

    /**
     * Returns the number of retained elements.
     *
     * @return a value from zero through the active element limit, or more after a whole-list seed
     */
    int size() {
        return this.elements.size();
    }

    /**
     * Copies retained elements into one immutable list value.
     *
     * @return a new accumulated list
     */
    @NotNull
    ListValue build() {
        return new ListValue(this.elements);
    }

    /**
     * Retains one element or reports the first crossing definition.
     *
     * @param definition the definition whose contribution crosses the limit
     * @param element the element to retain when space remains
     * @return {@code true} when retained, otherwise {@code false}
     */
    private boolean add(@NotNull final Definition definition, @NotNull final ListValue.Element element) {
        if (this.elements.size() < this.context.limits().maxListElements()) {
            this.elements.add(element);
            return true;
        }
        if (!this.reported) {
            this.context.diagnostics().error(
                    KitConfigCodes.TOO_MANY_LIST_ELEMENTS,
                    valueAnchor(definition),
                    Arg.code("path", this.context.path().toString()),
                    Arg.number("limit", this.context.limits().maxListElements()));
            this.reported = true;
        }
        return false;
    }

    /**
     * Selects the preferred value-oriented source anchor.
     *
     * @param definition the definition to inspect
     * @return value, complete, or key site in preference order, or {@code null}
     */
    @Nullable
    private static Span valueAnchor(@NotNull final Definition definition) {
        if (definition.valueSite() != null) {
            return definition.valueSite();
        }
        if (definition.site() != null) {
            return definition.site();
        }
        return definition.keySite();
    }
}
