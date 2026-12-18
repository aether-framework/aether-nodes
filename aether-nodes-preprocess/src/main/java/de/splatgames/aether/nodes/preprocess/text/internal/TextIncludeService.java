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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.IncludeService;
import de.splatgames.aether.nodes.preprocess.directive.TextualInclude;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Implements callback-scoped textual include access by delegating policy and graph work to the owning session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TextIncludeService implements IncludeService {

    /**
     * Stores the owning session.
     */
    @NotNull
    private final TextSession session;

    /**
     * Stores the owning callback context.
     */
    @NotNull
    private final CallbackContext context;

    /**
     * Creates one callback-scoped service.
     *
     * @param session the owning session
     * @param context the owning callback context
     * @throws NullPointerException if an argument is {@code null}
     */
    public TextIncludeService(@NotNull final TextSession session,
            @NotNull final CallbackContext context) {
        this.session = Objects.requireNonNull(session, "session");
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Resolves and loads one handler-only include request.
     *
     * @param line the current directive line
     * @param request the exact resolver request
     * @param searchBase the optional explicit base
     * @return an entry, skip, or reported failure
     */
    @NotNull
    @Override
    public TextualInclude include(@NotNull final DirectiveLine line,
            @NotNull final String request,
            @Nullable final ResourceId searchBase) {
        this.requireHandler();
        return this.session.include(this.context, line, request, searchBase, true);
    }

    /**
     * Resolves and loads one handler-only request without a relative base.
     *
     * @param line the current directive line
     * @param request the exact resolver request
     * @return an entry, skip, or reported failure
     */
    @NotNull
    @Override
    public TextualInclude includeWithoutBase(@NotNull final DirectiveLine line,
            @NotNull final String request) {
        this.requireHandler();
        return this.session.include(this.context, line, request, null, false);
    }

    /**
     * Marks the current handler unit for one-time textual inclusion.
     */
    @Override
    public void markOnce() {
        this.requireHandler();
        this.session.markOnce(this.context);
    }

    /**
     * Returns immutable configured include options.
     *
     * @return the session include options
     */
    @NotNull
    @Override
    public IncludeOptions options() {
        this.context.requireValid();
        return this.session.includeOptions();
    }

    /**
     * Rejects include operations outside an active directive handler.
     *
     * @throws IllegalStateException if the context is not a directive handler
     */
    private void requireHandler() {
        this.context.requireValid();
        if (!this.context.isDirectiveHandler()) {
            throw new IllegalStateException("include services are available only from directive handlers");
        }
    }
}
