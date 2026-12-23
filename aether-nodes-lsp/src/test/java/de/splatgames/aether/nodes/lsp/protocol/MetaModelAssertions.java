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

package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies bidirectional codec and property-coverage assertions against both bundled LSP meta models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MetaModelAssertions {

    /**
     * Prevents construction of the assertion namespace.
     */
    private MetaModelAssertions() {
    }

    /**
     * Checks one case against the 3.17 and 3.18 models.
     *
     * @param testCase protocol type and samples
     */
    static void assertConforms(@NotNull final ConformanceCase<?> testCase) {
        assertModel(testCase, MetaModel.v317(), testCase.structure317(), true);
        assertModel(testCase, MetaModel.v318(), testCase.structure318(), false);
    }

    /**
     * Captures the wildcard case type for codec round-trip checks.
     *
     * @param <T> protocol Java type
     * @param testCase protocol case
     * @param model selected meta model
     * @param name selected declaration name
     * @param baseline whether the selected model is the 3.17 baseline
     */
    private static <T> void assertModel(@NotNull final ConformanceCase<T> testCase,
            @NotNull final MetaModel model,
            @NotNull final String name,
            final boolean baseline) {
        final JsonValue type = declarationType(model, name);
        final List<MetaModel.Property> properties = model.properties(type);
        final JsonObject full = object(testCase.codec().encode(testCase.full()));
        final JsonObject minimal = object(testCase.codec().encode(testCase.minimal()));
        final String label = testCase.type().getSimpleName() + " against " + model.version();

        assertThat(model.check(full, type, "")).as(label + " full shape").isEmpty();
        assertThat(model.check(minimal, type, "")).as(label + " minimal shape").isEmpty();

        final Set<String> required = new LinkedHashSet<>();
        final Set<String> allRepresented = new LinkedHashSet<>();
        for (final MetaModel.Property property : properties) {
            if (!property.optional()) {
                required.add(property.name());
            }
            if (!testCase.omitted().containsKey(property.name())) {
                allRepresented.add(property.name());
            }
        }
        assertThat(minimal.members().keySet()).as(label + " required keys").containsExactlyElementsOf(required);
        assertThat(full.members().keySet()).as(label + " full keys").containsExactlyElementsOf(allRepresented);

        for (final Map.Entry<String, String> omission : testCase.omitted().entrySet()) {
            if (baseline && properties.stream().noneMatch(property -> property.name().equals(omission.getKey()))) {
                // A property that joined after 3.17. The check against 3.18 still requires the name to exist.
                continue;
            }
            final MetaModel.Property property = property(properties, omission.getKey());
            assertThat(property.optional()).as(label + " omitted " + omission).isTrue();
            assertThat(full.has(omission.getKey())).as(label + " does not emit " + omission).isFalse();
        }
        if (baseline) {
            assertGates(testCase, model.postBaselinePaths(full, type), label + " full");
            assertGates(testCase, model.postBaselinePaths(minimal, type), label + " minimal");
            assertThat(testCase.gated()).as(label + " gated set names emitted members")
                    .allMatch(full::has);
        }

        assertRoundTrip(testCase.codec(), testCase.full(), full, label + " full");
        assertRoundTrip(testCase.codec(), testCase.minimal(), minimal, label + " minimal");
    }

    /**
     * Requires an explicit top-level gate for every post-baseline path in one encoded sample.
     *
     * @param testCase protocol case declaring the available top-level gates
     * @param paths post-baseline paths in deterministic wire order
     * @param label assertion label
     */
    private static void assertGates(@NotNull final ConformanceCase<?> testCase,
            @NotNull final List<String> paths,
            @NotNull final String label) {
        for (final String path : paths) {
            final String member = topLevelMember(path);
            assertThat(testCase.gated().contains(member))
                    .as(label + " gates post-3.17 member " + member + " at " + path)
                    .isTrue();
        }
    }

    /**
     * Returns the top-level member that contains one non-root JSON-pointer-like path.
     *
     * @param path emitted member path
     * @return top-level member name
     */
    @NotNull
    private static String topLevelMember(@NotNull final String path) {
        if (path.isEmpty() || path.charAt(0) != '/') {
            throw new AssertionError("post-baseline value has no containing member: " + path);
        }
        final int separator = path.indexOf('/', 1);
        return path.substring(1, separator < 0 ? path.length() : separator);
    }

    /**
     * Produces a type descriptor for a structure, alias, one inline property selected as {@code Owner.member} or one
     * alternative of a union alias selected as {@code Alias#index}.
     *
     * @param model selected meta model
     * @param name declaration name or selector
     * @return structure-like type descriptor
     */
    @NotNull
    private static JsonValue declarationType(@NotNull final MetaModel model, @NotNull final String name) {
        final int separator = name.indexOf('.');
        if (separator >= 0) {
            final String owner = name.substring(0, separator);
            final String member = name.substring(separator + 1);
            final JsonValue ownerType = JsonObject.builder()
                    .put("kind", "reference")
                    .put("name", owner)
                    .build();
            return property(model.properties(ownerType), member).type();
        }
        final int alternative = name.indexOf('#');
        if (alternative >= 0) {
            final JsonObject union = object(declarationType(model, name.substring(0, alternative)));
            return ((JsonArray) union.require("items")).elements()
                    .get(Integer.parseInt(name.substring(alternative + 1)));
        }
        if (model.structure(name) != null) {
            return JsonObject.builder().put("kind", "reference").put("name", name).build();
        }
        final JsonObject alias = model.typeAlias(name);
        if (alias != null) {
            return alias.require("type");
        }
        throw new AssertionError("missing meta-model declaration " + name);
    }

    /**
     * Finds one required property descriptor by name.
     *
     * @param properties effective properties
     * @param name required property name
     * @return matching descriptor
     */
    @NotNull
    private static MetaModel.Property property(@NotNull final List<MetaModel.Property> properties,
            @NotNull final String name) {
        for (final MetaModel.Property property : properties) {
            if (property.name().equals(name)) {
                return property;
            }
        }
        throw new AssertionError("unknown omitted property " + name);
    }

    /**
     * Checks value equality and stable re-encoding after decode.
     *
     * @param <T> protocol Java type
     * @param codec protocol codec
     * @param expected original Java value
     * @param encoded original JSON object
     * @param label assertion label
     */
    private static <T> void assertRoundTrip(@NotNull final de.splatgames.aether.nodes.json.codec.JsonCodec<T> codec,
            @NotNull final T expected,
            @NotNull final JsonObject encoded,
            @NotNull final String label) {
        final T decoded = codec.decode(encoded);
        assertThat(decoded).as(label + " decoded value").isEqualTo(expected);
        assertThat(codec.encode(decoded)).as(label + " re-encoding").isEqualTo(encoded);
    }

    /**
     * Requires an encoded protocol sample to be an object.
     *
     * @param value encoded value
     * @return object value
     */
    @NotNull
    private static JsonObject object(@NotNull final JsonValue value) {
        if (value instanceof JsonObject object) {
            return object;
        }
        throw new AssertionError("protocol case did not encode an object: " + value);
    }
}
