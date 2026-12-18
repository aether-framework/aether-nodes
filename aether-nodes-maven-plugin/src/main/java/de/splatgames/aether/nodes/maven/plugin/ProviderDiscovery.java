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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.DriverCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Discovers and deterministically selects compiler providers from a Maven plugin class realm.
 *
 * <p>Discovery instantiates every declared provider and calls each provider's {@link CompilerDriverProvider#language()}
 * exactly once on the calling thread. Candidates are sorted by language and then provider binary name, independent of
 * service-file order. A missing, ambiguous, or unknown selection is returned as a locationless diagnostic rather than
 * thrown.
 *
 * <p>The operation is stateless and thread-safe. Its cost is linear apart from sorting the discovered providers.
 * Provider constructors and language accessors define their own side effects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProviderSelection
 */
@ApiStatus.Internal
public final class ProviderDiscovery {

    /**
     * Prevents construction of the stateless discovery entry point.
     */
    private ProviderDiscovery() {
    }

    /**
     * Selects one compiler provider from services visible to a plugin class realm.
     *
     * <p>A {@code null} or empty language requests automatic selection. Automatic selection succeeds only when exactly
     * one provider exists. A configured language succeeds only when exactly one provider declares it. Duplicate service
     * declarations for one provider class are ignored by {@link ServiceLoader}.
     *
     * <p>{@code AN0875} reports an empty provider set, even when a language was configured. {@code AN0876} reports all
     * candidates that remain ambiguous. {@code AN0877} reports the configured language and the sorted distinct
     * available languages.
     *
     * @param realm plugin class realm used for service discovery
     * @param language configured language, or {@code null} or empty for automatic selection
     * @return selected provider or deterministic problem diagnostic
     * @throws NullPointerException if {@code realm} is {@code null}
     * @throws ServiceConfigurationError if a provider declaration cannot be loaded or instantiated
     * @throws IllegalStateException if a provider returns {@code null} or throws while reporting its language
     */
    @NotNull
    public static ProviderSelection select(@NotNull final ClassLoader realm,
            @Nullable final String language) {
        Objects.requireNonNull(realm, "realm");
        final List<Map.Entry<String, CompilerDriverProvider>> candidates = new ArrayList<>();
        for (final CompilerDriverProvider provider : ServiceLoader.load(CompilerDriverProvider.class, realm)) {
            final String providerLanguage = readLanguage(provider);
            candidates.add(Map.entry(providerLanguage, provider));
        }
        candidates.sort(ProviderDiscovery::compare);
        if (candidates.isEmpty()) {
            return noProvider();
        }
        if (language == null || language.isEmpty()) {
            if (candidates.size() == 1) {
                return new ProviderSelection.Selected(candidates.getFirst().getValue());
            }
            return ambiguous(candidates);
        }
        final List<Map.Entry<String, CompilerDriverProvider>> matches = new ArrayList<>();
        for (final Map.Entry<String, CompilerDriverProvider> candidate : candidates) {
            if (candidate.getKey().equals(language)) {
                matches.add(candidate);
            }
        }
        if (matches.size() == 1) {
            return new ProviderSelection.Selected(matches.getFirst().getValue());
        }
        if (matches.size() > 1) {
            return ambiguous(matches);
        }
        return unknownLanguage(language, candidates);
    }

    /**
     * Reads a provider language once and normalizes contract failures.
     *
     * @param provider instantiated service provider
     * @return non-null declared language
     * @throws IllegalStateException if the provider returns {@code null} or throws a runtime exception
     */
    @NotNull
    private static String readLanguage(@NotNull final CompilerDriverProvider provider) {
        final String providerName = provider.getClass().getName();
        final String language;
        try {
            language = provider.language();
        } catch (final RuntimeException failure) {
            throw new IllegalStateException(
                    "compiler provider " + providerName + " failed to report its language",
                    failure);
        }
        if (language == null) {
            throw new IllegalStateException("compiler provider " + providerName + " returned no language");
        }
        return language;
    }

    /**
     * Orders candidates by language and provider binary name.
     *
     * @param left first candidate
     * @param right second candidate
     * @return negative, zero, or positive according to deterministic candidate order
     */
    private static int compare(@NotNull final Map.Entry<String, CompilerDriverProvider> left,
            @NotNull final Map.Entry<String, CompilerDriverProvider> right) {
        final int languageOrder = left.getKey().compareTo(right.getKey());
        if (languageOrder != 0) {
            return languageOrder;
        }
        return left.getValue().getClass().getName().compareTo(right.getValue().getClass().getName());
    }

    /**
     * Creates the diagnostic for an empty service set.
     *
     * @return {@code AN0875} problem result
     */
    @NotNull
    private static ProviderSelection noProvider() {
        final Diagnostic diagnostic = Diagnostic.builder(
                DriverCodes.NO_COMPILER_PROVIDER,
                DriverCodes.NO_COMPILER_PROVIDER.template().bind()).build();
        return new ProviderSelection.Problem(diagnostic);
    }

    /**
     * Creates the diagnostic for several remaining candidates.
     *
     * @param candidates sorted ambiguous candidates
     * @return {@code AN0876} problem result
     */
    @NotNull
    private static ProviderSelection ambiguous(
            @NotNull final List<Map.Entry<String, CompilerDriverProvider>> candidates) {
        final List<String> descriptions = new ArrayList<>(candidates.size());
        for (final Map.Entry<String, CompilerDriverProvider> candidate : candidates) {
            descriptions.add(candidate.getKey() + " (" + candidate.getValue().getClass().getName() + ")");
        }
        final Diagnostic diagnostic = Diagnostic.builder(
                DriverCodes.AMBIGUOUS_COMPILER_PROVIDER,
                DriverCodes.AMBIGUOUS_COMPILER_PROVIDER.template().bind(
                        Arg.text("compilers", String.join(", ", descriptions)))).build();
        return new ProviderSelection.Problem(diagnostic);
    }

    /**
     * Creates the diagnostic for a configured language with no matching provider.
     *
     * @param language requested language
     * @param candidates all sorted candidates
     * @return {@code AN0877} problem result
     */
    @NotNull
    private static ProviderSelection unknownLanguage(@NotNull final String language,
            @NotNull final List<Map.Entry<String, CompilerDriverProvider>> candidates) {
        final Set<String> distinctLanguages = new LinkedHashSet<>();
        for (final Map.Entry<String, CompilerDriverProvider> candidate : candidates) {
            distinctLanguages.add(candidate.getKey());
        }
        final Diagnostic diagnostic = Diagnostic.builder(
                DriverCodes.UNKNOWN_COMPILER_LANGUAGE,
                DriverCodes.UNKNOWN_COMPILER_LANGUAGE.template().bind(
                        Arg.code("language", language),
                        Arg.text("languages", String.join(", ", distinctLanguages)))).build();
        return new ProviderSelection.Problem(diagnostic);
    }
}
