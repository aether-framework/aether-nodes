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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Reports that a source-map addition would exceed a configured limit.
 *
 * <p>{@link SourceMap} throws the exception before publishing any part of the failed addition, so the map and its next
 * id remain unchanged. Callers can convert the value to a diagnostic and use {@link #site()} to recover the relevant
 * origin chain. Included additions use their directive, synthetic additions their cause, expanded additions their call
 * site and root additions no site.
 *
 * <p>{@link #actual()} is the proposed live count for {@link SourceLimit#UNITS}, next allocated count for {@link
 * SourceLimit#ALLOCATED_IDS}, proposed unit or total length for length limits, and proposed depth for depth limits.
 * Instances are stackless and suppression is disabled. The optional site is transient and is not retained by Java
 * serialization.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=limits :
 * final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
 * sources.addRoot(SourceText.of("a", "1"));
 * try {
 *     sources.addRoot(SourceText.of("b", "2"));
 * } catch (final SourceLimitException exception) {
 *     return exception.limit();
 * }
 * throw new IllegalStateException("the configured source limit was not enforced");
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceLimits
 * @see SourceMap
 */
public final class SourceLimitException extends RuntimeException {

    /**
     * Preserves the serialized scalar field form across releases.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Identifies the exceeded dimension.
     */
    @NotNull
    private final SourceLimit limit;

    /**
     * Stores the configured inclusive maximum.
     */
    private final long maximum;

    /**
     * Stores the rejected proposed value.
     */
    private final long actual;

    /**
     * Locates the addition that exceeded the limit without serializing lineage-relative state.
     */
    @Nullable
    private final transient Span site;

    /**
     * Creates a stackless limit failure with a stable message.
     *
     * @param limit the exceeded source dimension
     * @param maximum the configured inclusive maximum
     * @param actual the rejected proposed value
     * @param site the addition site, or {@code null} when no source site exists
     * @throws NullPointerException if {@code limit} is {@code null}
     */
    public SourceLimitException(@NotNull final SourceLimit limit, final long maximum, final long actual,
                                @Nullable final Span site) {
        super(message(limit, maximum, actual, site), null, false, false);
        this.limit = limit;
        this.maximum = maximum;
        this.actual = actual;
        this.site = site;
    }

    /**
     * Returns the exceeded source dimension.
     *
     * @return the limit that rejected the addition
     */
    @NotNull
    @Contract(pure = true)
    public SourceLimit limit() {
        return this.limit;
    }

    /**
     * Returns the configured inclusive maximum.
     *
     * @return the maximum accepted value
     */
    @Contract(pure = true)
    public long maximum() {
        return this.maximum;
    }

    /**
     * Returns the rejected proposed value.
     *
     * @return the value greater than {@link #maximum()}
     */
    @Contract(pure = true)
    public long actual() {
        return this.actual;
    }

    /**
     * Returns the source location associated with the attempted addition.
     *
     * @return the directive, cause or call site, or {@code null} for a root addition
     */
    @Nullable
    @Contract(pure = true)
    public Span site() {
        return this.site;
    }

    /**
     * Validates the limit before formatting the constructor's superclass argument.
     *
     * @param limit the exceeded dimension
     * @param maximum the configured maximum
     * @param actual the rejected value
     * @param site the optional source site
     * @return the stable exception message
     * @throws NullPointerException if {@code limit} is {@code null}
     */
    @NotNull
    private static String message(@NotNull final SourceLimit limit, final long maximum, final long actual,
                                  @Nullable final Span site) {
        Objects.requireNonNull(limit, "limit");
        return "source limit " + limit + " exceeded: " + actual + " > " + maximum
                + (site == null ? "" : " at " + site);
    }
}
