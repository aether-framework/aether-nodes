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
package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Runs a signature help provider under one already-open analysis snapshot.
 *
 * <p>The result needs no check against the text, because its indexes and ranges refer to the signatures and are
 * validated where they are created.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class SignatureRunner {

    /**
     * Prevents construction of the static request runner.
     */
    private SignatureRunner() {
        throw new AssertionError("no instances");
    }

    /**
     * Asks the provider for the call around the caret.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param provider the registered provider
     * @param offset the validated current-text offset
     * @param trigger what made the client ask
     * @return the signatures, or {@code null} outside a call
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails
     */
    @Nullable
    public static SignatureHelp help(@NotNull final Snapshot snapshot,
                                     @NotNull final HostEnvironment environment,
                                     @NotNull final FileId file,
                                     @NotNull final VfsPath path,
                                     @NotNull final SourceText text,
                                     @NotNull final SignatureHelpProvider provider,
                                     final int offset,
                                     @NotNull final SignatureHelpTrigger trigger) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(trigger, "trigger");
        return FeatureRunner.call(snapshot, environment, file, path, text, FeatureOperations.SIGNATURE_HELP,
                context -> provider.signatureHelp(context, offset, trigger), help -> help);
    }
}
