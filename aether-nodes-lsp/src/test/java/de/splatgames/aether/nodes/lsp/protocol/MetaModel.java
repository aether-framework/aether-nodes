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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Loads and interprets the official LSP meta model for codec conformance tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MetaModel {

    /**
     * Cached 3.17 model.
     */
    @NotNull
    private static final MetaModel V317 = load("/lsp/metaModel-3.17.json");

    /**
     * Cached 3.18 model.
     */
    @NotNull
    private static final MetaModel V318 = load("/lsp/metaModel-3.18.json");

    /**
     * Complete root model.
     */
    @NotNull
    private final JsonObject root;

    /**
     * Structures indexed by declared name.
     */
    @NotNull
    private final Map<String, JsonObject> structures;

    /**
     * Enumerations indexed by declared name.
     */
    @NotNull
    private final Map<String, JsonObject> enumerations;

    /**
     * Type aliases indexed by declared name.
     */
    @NotNull
    private final Map<String, JsonObject> aliases;

    /**
     * Indexes all named declarations while retaining the complete model.
     *
     * @param root parsed meta-model root
     */
    private MetaModel(@NotNull final JsonObject root) {
        this.root = root;
        this.structures = index(root, "structures");
        this.enumerations = index(root, "enumerations");
        this.aliases = index(root, "typeAliases");
    }

    /**
     * Returns the cached LSP 3.17 model.
     *
     * @return the parsed model
     */
    @NotNull
    public static MetaModel v317() {
        return V317;
    }

    /**
     * Returns the cached LSP 3.18 model.
     *
     * @return the parsed model
     */
    @NotNull
    public static MetaModel v318() {
        return V318;
    }

    /**
     * Returns the declared meta-model version.
     *
     * @return the exact version text
     */
    @NotNull
    String version() {
        return string(object(this.root.require("metaData")), "version");
    }

    /**
     * Finds a structure by exact name.
     *
     * @param name the declaration name
     * @return the structure object, or {@code null} when absent
     */
    @Nullable
    JsonObject structure(@NotNull final String name) {
        return this.structures.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Finds an enumeration by exact name.
     *
     * @param name the declaration name
     * @return the enumeration object, or {@code null} when absent
     */
    @Nullable
    JsonObject enumeration(@NotNull final String name) {
        return this.enumerations.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Finds a type alias by exact name.
     *
     * @param name the declaration name
     * @return the alias object, or {@code null} when absent
     */
    @Nullable
    JsonObject typeAlias(@NotNull final String name) {
        return this.aliases.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Finds a request declaration by exact method name.
     *
     * @param method exact protocol method
     * @return request declaration
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if the method is unknown
     */
    @NotNull
    JsonObject request(@NotNull final String method) {
        return this.method("requests", method);
    }

    /**
     * Finds a notification declaration by exact method name.
     *
     * @param method exact protocol method
     * @return notification declaration
     * @throws NullPointerException if {@code method} is {@code null}
     * @throws IllegalArgumentException if the method is unknown
     */
    @NotNull
    JsonObject notification(@NotNull final String method) {
        return this.method("notifications", method);
    }

    /**
     * Finds one declaration in a top-level method array.
     *
     * @param member root array member
     * @param method exact protocol method
     * @return matching declaration
     * @throws IllegalArgumentException if no declaration matches
     */
    @NotNull
    private JsonObject method(@NotNull final String member, @NotNull final String method) {
        Objects.requireNonNull(method, "method");
        for (final JsonValue value : array(this.root, member).elements()) {
            final JsonObject declaration = object(value);
            if (method.equals(string(declaration, "method"))) {
                return declaration;
            }
        }
        throw new IllegalArgumentException("unknown " + member + " method: " + method);
    }

    /**
     * Resolves the effective property sequence of a structure-like type reference.
     *
     * @param typeRef reference, literal, or structure-union alias type
     * @return effective properties in inherited, mixed-in, and local order
     */
    @NotNull
    List<Property> properties(@NotNull final JsonValue typeRef) {
        final JsonObject type = object(typeRef);
        return switch (string(type, "kind")) {
            case "reference" -> this.propertiesOfReference(string(type, "name"));
            case "literal" -> ownProperties(object(type.require("value")));
            case "or" -> this.unionProperties(array(type, "items"));
            default -> throw new IllegalArgumentException("not a structure-like type: " + type);
        };
    }

    /**
     * Type-checks one immutable sample against a meta-model type.
     *
     * @param value the sample value
     * @param type the meta-model type descriptor
     * @param pointer current JSON pointer text
     * @return all violations in deterministic traversal order
     */
    @NotNull
    public List<String> check(@NotNull final JsonValue value,
            @NotNull final JsonValue type,
            @NotNull final String pointer) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(pointer, "pointer");
        final List<String> failures = new ArrayList<>();
        this.checkInto(value, object(type), pointer, failures);
        return List.copyOf(failures);
    }

    /**
     * Finds every emitted member or enumeration value introduced after the 3.17 baseline.
     *
     * <p>Returned paths are JSON-pointer-like paths in deterministic wire order. The method follows nested structures,
     * arrays, aliases, intersections, selected union branches, and known enumeration values.
     *
     * @param value encoded sample value already validated against {@code type}
     * @param type meta-model type descriptor
     * @return paths whose represented protocol elements require a capability or peer-version gate
     */
    @NotNull
    public List<String> postBaselinePaths(@NotNull final JsonValue value, @NotNull final JsonValue type) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(type, "type");
        final List<String> result = new ArrayList<>();
        this.collectPostBaselinePaths(value, object(type), "", result);
        return List.copyOf(result);
    }

    /**
     * Returns one top-level declaration-array size for count assertions.
     *
     * @param name the root array member
     * @return the number of declarations
     */
    int count(@NotNull final String name) {
        return array(this.root, name).size();
    }

    /**
     * Parses the leading semantic-version triple while ignoring following prose.
     *
     * @param since text beginning with {@code major.minor} and an optional patch, also behind the word {@code version}
     * @return a three-element {@code major, minor, patch} array
     * @throws NullPointerException if {@code since} is {@code null}
     * @throws IllegalArgumentException if the text has no leading version
     */
    static int @NotNull [] version(@NotNull final String since) {
        Objects.requireNonNull(since, "since");
        final int[] result = new int[3];
        int part = 0;
        int index = since.startsWith("version ") ? "version ".length() : 0;
        while (part < 3) {
            final int start = index;
            while (index < since.length() && Character.isDigit(since.charAt(index))) {
                index++;
            }
            if (start == index) {
                throw new IllegalArgumentException("invalid leading version: " + since);
            }
            result[part++] = Integer.parseInt(since.substring(start, index));
            if (index >= since.length() || since.charAt(index) != '.') {
                break;
            }
            index++;
        }
        if (part < 2) {
            throw new IllegalArgumentException("invalid leading version: " + since);
        }
        return result;
    }

    /**
     * Loads one bundled model as strict UTF-8 and fails class initialization on an invalid resource.
     *
     * @param resource absolute class resource name
     * @return parsed model
     */
    @NotNull
    private static MetaModel load(@NotNull final String resource) {
        try (InputStream input = MetaModel.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new AssertionError("missing meta-model resource " + resource);
            }
            return new MetaModel(object(Json.readUtf8(input.readAllBytes()).valueOrThrow()));
        } catch (final IOException failure) {
            throw new AssertionError("cannot read meta-model resource " + resource, failure);
        }
    }

    /**
     * Indexes a named declaration array without changing source order.
     *
     * @param root the model root
     * @param member declaration-array member name
     * @return unmodifiable name-to-declaration mapping
     */
    @NotNull
    private static Map<String, JsonObject> index(@NotNull final JsonObject root,
            @NotNull final String member) {
        final Map<String, JsonObject> result = new LinkedHashMap<>();
        for (final JsonValue value : array(root, member).elements()) {
            final JsonObject declaration = object(value);
            result.put(string(declaration, "name"), declaration);
        }
        return Map.copyOf(result);
    }

    /**
     * Resolves one named structure or structure-like alias.
     *
     * @param name the reference name
     * @return resolved property sequence
     */
    @NotNull
    private List<Property> propertiesOfReference(@NotNull final String name) {
        final JsonObject structure = this.structures.get(name);
        if (structure != null) {
            return this.structureProperties(structure);
        }
        final JsonObject alias = this.aliases.get(name);
        if (alias != null) {
            return this.properties(alias.require("type"));
        }
        throw new IllegalArgumentException("unknown structure-like reference " + name);
    }

    /**
     * Resolves inherited and mixed-in properties before local overriding properties.
     *
     * @param structure the structure declaration
     * @return merged effective properties
     */
    @NotNull
    private List<Property> structureProperties(@NotNull final JsonObject structure) {
        final Map<String, Property> result = new LinkedHashMap<>();
        for (final JsonValue parent : optionalArray(structure, "extends")) {
            for (final Property property : this.properties(parent)) {
                result.put(property.name(), property);
            }
        }
        for (final JsonValue mixin : optionalArray(structure, "mixins")) {
            for (final Property property : this.properties(mixin)) {
                result.put(property.name(), property);
            }
        }
        for (final Property property : ownProperties(structure)) {
            result.put(property.name(), property);
        }
        return List.copyOf(result.values());
    }

    /**
     * Merges branch properties and makes a property optional when any branch omits it or marks it optional.
     *
     * @param branches union branches
     * @return merged property sequence
     */
    @NotNull
    private List<Property> unionProperties(@NotNull final JsonArray branches) {
        final Map<String, Property> first = new LinkedHashMap<>();
        final Map<String, Integer> counts = new LinkedHashMap<>();
        final Set<String> optional = new LinkedHashSet<>();
        for (final JsonValue branch : branches.elements()) {
            final List<Property> properties = this.properties(branch);
            for (final Property property : properties) {
                first.putIfAbsent(property.name(), property);
                counts.merge(property.name(), 1, Integer::sum);
                if (property.optional()) {
                    optional.add(property.name());
                }
            }
        }
        final List<Property> result = new ArrayList<>();
        for (final Property property : first.values()) {
            final boolean isOptional = optional.contains(property.name())
                    || counts.get(property.name()) < branches.size();
            result.add(new Property(
                    property.name(), isOptional, property.type(), property.since(), property.deprecated()));
        }
        return List.copyOf(result);
    }

    /**
     * Reads directly declared properties from one structure or literal value.
     *
     * @param owner object carrying a properties array
     * @return copied property descriptors
     */
    @NotNull
    private static List<Property> ownProperties(@NotNull final JsonObject owner) {
        final JsonValue raw = owner.find("properties");
        if (raw == null) {
            return List.of();
        }
        final List<Property> result = new ArrayList<>();
        for (final JsonValue value : objectArray(raw).elements()) {
            final JsonObject property = object(value);
            result.add(new Property(
                    string(property, "name"),
                    bool(property, "optional"),
                    property.require("type"),
                    nullableString(property, "since"),
                    property.has("deprecated")));
        }
        return List.copyOf(result);
    }

    /**
     * Dispatches one type descriptor into the recursive test-only checker.
     *
     * @param value sample value
     * @param type type descriptor
     * @param pointer current pointer
     * @param failures mutable ordered failure list
     */
    private void checkInto(@NotNull final JsonValue value,
            @NotNull final JsonObject type,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        switch (string(type, "kind")) {
            case "base" -> checkBase(value, string(type, "name"), pointer, failures);
            case "reference" -> this.checkReference(value, string(type, "name"), pointer, failures);
            case "array" -> this.checkArray(value, type.require("element"), pointer, failures);
            case "or" -> this.checkOr(value, array(type, "items"), pointer, failures);
            case "and" -> this.checkAnd(value, array(type, "items"), pointer, failures);
            case "literal" -> this.checkObject(value, ownProperties(object(type.require("value"))), pointer, failures);
            case "stringLiteral" -> checkStringLiteral(value, string(type, "value"), pointer, failures);
            case "map" -> this.checkMap(value, type.require("value"), pointer, failures);
            case "tuple" -> this.checkTuple(value, array(type, "items"), pointer, failures);
            default -> failures.add(pointer + ": unsupported type kind " + string(type, "kind"));
        }
    }

    /**
     * Collects post-baseline properties and enumeration values reached through one valid sample value.
     *
     * @param value valid sample value
     * @param type current meta-model type descriptor
     * @param pointer current JSON-pointer-like path
     * @param paths mutable deterministic path list
     */
    private void collectPostBaselinePaths(@NotNull final JsonValue value,
            @NotNull final JsonObject type,
            @NotNull final String pointer,
            @NotNull final List<String> paths) {
        switch (string(type, "kind")) {
            case "reference" -> this.collectPostBaselineReference(
                    value, string(type, "name"), pointer, paths);
            case "array" -> this.collectPostBaselineArray(value, type.require("element"), pointer, paths);
            case "or" -> this.collectPostBaselineOr(value, array(type, "items"), pointer, paths);
            case "and" -> {
                for (final JsonValue item : array(type, "items").elements()) {
                    this.collectPostBaselinePaths(value, object(item), pointer, paths);
                }
            }
            case "literal" -> this.collectPostBaselineObject(
                    value, ownProperties(object(type.require("value"))), pointer, paths);
            case "map" -> this.collectPostBaselineMap(value, type.require("value"), pointer, paths);
            case "tuple" -> this.collectPostBaselineTuple(value, array(type, "items"), pointer, paths);
            case "base", "stringLiteral" -> {
                // Base and literal types do not carry nested version metadata.
            }
            default -> throw new AssertionError("unsupported type kind " + string(type, "kind"));
        }
    }

    /**
     * Collects post-baseline values through a named declaration.
     *
     * @param value valid sample value
     * @param name referenced declaration name
     * @param pointer current JSON-pointer-like path
     * @param paths mutable deterministic path list
     */
    private void collectPostBaselineReference(@NotNull final JsonValue value,
            @NotNull final String name,
            @NotNull final String pointer,
            @NotNull final List<String> paths) {
        if (name.equals("LSPAny") || name.equals("LSPObject") || name.equals("LSPArray")) {
            return;
        }
        final JsonObject structure = this.structures.get(name);
        if (structure != null) {
            this.collectPostBaselineObject(value, this.structureProperties(structure), pointer, paths);
            return;
        }
        final JsonObject enumeration = this.enumerations.get(name);
        if (enumeration != null) {
            for (final JsonValue candidate : array(enumeration, "values").elements()) {
                final JsonObject member = object(candidate);
                if (member.require("value").equals(value) && isPostBaseline(nullableString(member, "since"))) {
                    paths.add(pointer);
                    return;
                }
            }
            return;
        }
        final JsonObject alias = this.aliases.get(name);
        if (alias != null) {
            this.collectPostBaselinePaths(value, object(alias.require("type")), pointer, paths);
            return;
        }
        throw new AssertionError("unknown reference " + name);
    }

    /**
     * Collects post-baseline values from a structure or literal object.
     *
     * @param value valid object value
     * @param properties effective property descriptors
     * @param pointer current JSON-pointer-like path
     * @param paths mutable deterministic path list
     */
    private void collectPostBaselineObject(@NotNull final JsonValue value,
            @NotNull final List<Property> properties,
            @NotNull final String pointer,
            @NotNull final List<String> paths) {
        if (!(value instanceof JsonObject object)) {
            return;
        }
        for (final Property property : properties) {
            final JsonValue member = object.find(property.name());
            if (member == null) {
                continue;
            }
            final String memberPointer = child(pointer, property.name());
            if (isPostBaseline(property.since())) {
                paths.add(memberPointer);
            }
            this.collectPostBaselinePaths(member, object(property.type()), memberPointer, paths);
        }
    }

    /**
     * Collects post-baseline values from every present array element.
     *
     * @param value valid array value
     * @param element element descriptor
     * @param pointer current JSON-pointer-like path
     * @param paths mutable deterministic path list
     */
    private void collectPostBaselineArray(@NotNull final JsonValue value,
            @NotNull final JsonValue element,
            @NotNull final String pointer,
            @NotNull final List<String> paths) {
        if (!(value instanceof JsonArray array)) {
            return;
        }
        for (int index = 0; index < array.size(); index++) {
            this.collectPostBaselinePaths(
                    array.get(index), object(element), child(pointer, Integer.toString(index)), paths);
        }
    }

    /**
     * Collects post-baseline values from the one union branch accepting the sample.
     *
     * @param value valid union value
     * @param branches candidate union branches
     * @param pointer current JSON-pointer-like path
     * @param paths mutable deterministic path list
     */
    private void collectPostBaselineOr(@NotNull final JsonValue value,
            @NotNull final JsonArray branches,
            @NotNull final String pointer,
            @NotNull final List<String> paths) {
        for (final JsonValue branch : branches.elements()) {
            final List<String> failures = new ArrayList<>();
            this.checkInto(value, object(branch), pointer, failures);
            if (failures.isEmpty()) {
                this.collectPostBaselinePaths(value, object(branch), pointer, paths);
                return;
            }
        }
    }

    /**
     * Collects post-baseline values from arbitrary members of a map.
     *
     * @param value valid object map
     * @param memberType map member descriptor
     * @param pointer current JSON-pointer-like path
     * @param paths mutable deterministic path list
     */
    private void collectPostBaselineMap(@NotNull final JsonValue value,
            @NotNull final JsonValue memberType,
            @NotNull final String pointer,
            @NotNull final List<String> paths) {
        if (!(value instanceof JsonObject object)) {
            return;
        }
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            this.collectPostBaselinePaths(
                    member.getValue(), object(memberType), child(pointer, member.getKey()), paths);
        }
    }

    /**
     * Collects post-baseline values from corresponding tuple elements.
     *
     * @param value valid tuple value
     * @param items tuple item descriptors
     * @param pointer current JSON-pointer-like path
     * @param paths mutable deterministic path list
     */
    private void collectPostBaselineTuple(@NotNull final JsonValue value,
            @NotNull final JsonArray items,
            @NotNull final String pointer,
            @NotNull final List<String> paths) {
        if (!(value instanceof JsonArray tuple)) {
            return;
        }
        for (int index = 0; index < tuple.size(); index++) {
            this.collectPostBaselinePaths(
                    tuple.get(index), object(items.get(index)), child(pointer, Integer.toString(index)), paths);
        }
    }

    /**
     * Determines whether a declared protocol version follows the 3.17 baseline.
     *
     * @param since optional protocol version text
     * @return {@code true} when the leading version is after 3.17
     */
    private static boolean isPostBaseline(@Nullable final String since) {
        if (since == null) {
            return false;
        }
        final int[] parsed = version(since);
        return parsed[0] > 3 || (parsed[0] == 3 && parsed[1] > 17);
    }

    /**
     * Checks one base type and its exact integer ranges.
     *
     * @param value sample value
     * @param name base type name
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private static void checkBase(@NotNull final JsonValue value,
            @NotNull final String name,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        final boolean valid = switch (name) {
            case "string", "DocumentUri", "URI", "RegExp" -> value instanceof JsonString;
            case "integer" -> exactInt(value, false);
            case "uinteger" -> exactInt(value, true);
            case "decimal" -> value instanceof JsonNumber;
            case "boolean" -> value instanceof JsonBoolean;
            case "null" -> value == de.splatgames.aether.nodes.json.JsonNull.INSTANCE;
            default -> false;
        };
        if (!valid) {
            failures.add(pointer + ": expected base " + name + ", found " + value);
        }
    }

    /**
     * Checks a reference to a structure, enumeration, alias, or permissive LSP base.
     *
     * @param value sample value
     * @param name reference name
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private void checkReference(@NotNull final JsonValue value,
            @NotNull final String name,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        if (name.equals("LSPAny")) {
            return;
        }
        if (name.equals("LSPObject")) {
            if (!(value instanceof JsonObject)) {
                failures.add(pointer + ": expected LSPObject");
            }
            return;
        }
        if (name.equals("LSPArray")) {
            if (!(value instanceof JsonArray)) {
                failures.add(pointer + ": expected LSPArray");
            }
            return;
        }
        final JsonObject structure = this.structures.get(name);
        if (structure != null) {
            this.checkObject(value, this.structureProperties(structure), pointer, failures);
            return;
        }
        final JsonObject enumeration = this.enumerations.get(name);
        if (enumeration != null) {
            this.checkEnumeration(value, enumeration, pointer, failures);
            return;
        }
        final JsonObject alias = this.aliases.get(name);
        if (alias != null) {
            this.checkInto(value, object(alias.require("type")), pointer, failures);
            return;
        }
        failures.add(pointer + ": unknown reference " + name);
    }

    /**
     * Checks required members, rejects unknown members, and checks every present value.
     *
     * @param value sample value
     * @param properties effective properties
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private void checkObject(@NotNull final JsonValue value,
            @NotNull final List<Property> properties,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        if (!(value instanceof JsonObject object)) {
            failures.add(pointer + ": expected object, found " + value);
            return;
        }
        final Map<String, Property> known = new LinkedHashMap<>();
        for (final Property property : properties) {
            known.put(property.name(), property);
            final JsonValue member = object.find(property.name());
            if (member == null) {
                if (!property.optional()) {
                    failures.add(child(pointer, property.name()) + ": missing required member");
                }
            } else {
                this.checkInto(member, object(property.type()), child(pointer, property.name()), failures);
            }
        }
        for (final String name : object.members().keySet()) {
            if (!known.containsKey(name)) {
                failures.add(child(pointer, name) + ": unknown member");
            }
        }
    }

    /**
     * Checks an enumeration base type and, unless custom values are supported, declared membership.
     *
     * @param value sample value
     * @param enumeration enumeration declaration
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private void checkEnumeration(@NotNull final JsonValue value,
            @NotNull final JsonObject enumeration,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        final int before = failures.size();
        checkBase(value, string(object(enumeration.require("type")), "name"), pointer, failures);
        if (failures.size() != before || bool(enumeration, "supportsCustomValues")) {
            return;
        }
        for (final JsonValue candidate : array(enumeration, "values").elements()) {
            if (object(candidate).require("value").equals(value)) {
                return;
            }
        }
        failures.add(pointer + ": value is not a declared member of " + string(enumeration, "name"));
    }

    /**
     * Checks every array element against one descriptor.
     *
     * @param value sample value
     * @param element element descriptor
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private void checkArray(@NotNull final JsonValue value,
            @NotNull final JsonValue element,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        if (!(value instanceof JsonArray array)) {
            failures.add(pointer + ": expected array, found " + value);
            return;
        }
        for (int index = 0; index < array.size(); index++) {
            this.checkInto(array.get(index), object(element), child(pointer, Integer.toString(index)), failures);
        }
    }

    /**
     * Accepts a union when any branch has no violations.
     *
     * @param value sample value
     * @param branches union branches
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private void checkOr(@NotNull final JsonValue value,
            @NotNull final JsonArray branches,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        for (final JsonValue branch : branches.elements()) {
            final List<String> branchFailures = new ArrayList<>();
            this.checkInto(value, object(branch), pointer, branchFailures);
            if (branchFailures.isEmpty()) {
                return;
            }
        }
        failures.add(pointer + ": no union branch accepted the value");
    }

    /**
     * Requires every intersection branch to accept the value.
     *
     * @param value sample value
     * @param branches intersection branches
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private void checkAnd(@NotNull final JsonValue value,
            @NotNull final JsonArray branches,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        for (final JsonValue branch : branches.elements()) {
            this.checkInto(value, object(branch), pointer, failures);
        }
    }

    /**
     * Checks an exact string literal descriptor.
     *
     * @param value sample value
     * @param expected expected string content
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private static void checkStringLiteral(@NotNull final JsonValue value,
            @NotNull final String expected,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        if (!(value instanceof JsonString string) || !string.value().equals(expected)) {
            failures.add(pointer + ": expected string literal " + expected);
        }
    }

    /**
     * Checks every map value while accepting arbitrary member names.
     *
     * @param value sample value
     * @param element map value descriptor
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private void checkMap(@NotNull final JsonValue value,
            @NotNull final JsonValue element,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        if (!(value instanceof JsonObject map)) {
            failures.add(pointer + ": expected map object");
            return;
        }
        for (final Map.Entry<String, JsonValue> entry : map.members().entrySet()) {
            this.checkInto(entry.getValue(), object(element), child(pointer, entry.getKey()), failures);
        }
    }

    /**
     * Checks a fixed-length tuple.
     *
     * @param value sample value
     * @param items tuple item descriptors
     * @param pointer current pointer
     * @param failures mutable failure list
     */
    private void checkTuple(@NotNull final JsonValue value,
            @NotNull final JsonArray items,
            @NotNull final String pointer,
            @NotNull final List<String> failures) {
        if (!(value instanceof JsonArray tuple) || tuple.size() != items.size()) {
            failures.add(pointer + ": expected tuple of size " + items.size());
            return;
        }
        for (int index = 0; index < items.size(); index++) {
            this.checkInto(
                    tuple.get(index), object(items.get(index)), child(pointer, Integer.toString(index)), failures);
        }
    }

    /**
     * Checks exact signed-int representability and optional non-negativity.
     *
     * @param value sample value
     * @param unsigned whether negative values are rejected
     * @return {@code true} for an exact in-range integer
     */
    private static boolean exactInt(@NotNull final JsonValue value, final boolean unsigned) {
        if (!(value instanceof JsonNumber number)) {
            return false;
        }
        try {
            final int integer = number.intValueExact();
            return !unsigned || integer >= 0;
        } catch (final ArithmeticException failure) {
            return false;
        }
    }

    /**
     * Requires a JSON object in trusted meta-model data.
     *
     * @param value candidate value
     * @return object value
     */
    @NotNull
    private static JsonObject object(@NotNull final JsonValue value) {
        if (value instanceof JsonObject object) {
            return object;
        }
        throw new AssertionError("expected meta-model object, found " + value);
    }

    /**
     * Requires a JSON array member in trusted meta-model data.
     *
     * @param object source object
     * @param name member name
     * @return array value
     */
    @NotNull
    private static JsonArray array(@NotNull final JsonObject object, @NotNull final String name) {
        return objectArray(object.require(name));
    }

    /**
     * Requires a JSON array in trusted meta-model data.
     *
     * @param value candidate value
     * @return array value
     */
    @NotNull
    private static JsonArray objectArray(@NotNull final JsonValue value) {
        if (value instanceof JsonArray array) {
            return array;
        }
        throw new AssertionError("expected meta-model array, found " + value);
    }

    /**
     * Returns an optional array's elements or an empty list.
     *
     * @param object source object
     * @param name member name
     * @return array elements or an empty list
     */
    @NotNull
    private static List<JsonValue> optionalArray(@NotNull final JsonObject object,
            @NotNull final String name) {
        final JsonValue value = object.find(name);
        return value == null ? List.of() : objectArray(value).elements();
    }

    /**
     * Requires string content from trusted meta-model data.
     *
     * @param object source object
     * @param name member name
     * @return string content
     */
    @NotNull
    private static String string(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonValue value = object.require(name);
        if (value instanceof JsonString string) {
            return string.value();
        }
        throw new AssertionError("expected meta-model string at " + name);
    }

    /**
     * Reads optional string content from trusted meta-model data.
     *
     * @param object source object
     * @param name member name
     * @return string content or {@code null}
     */
    @Nullable
    private static String nullableString(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonValue value = object.find(name);
        if (value == null) {
            return null;
        }
        if (value instanceof JsonString string) {
            return string.value();
        }
        throw new AssertionError("expected optional meta-model string at " + name);
    }

    /**
     * Reads an optional boolean with a false default from trusted meta-model data.
     *
     * @param object source object
     * @param name member name
     * @return present boolean or {@code false}
     */
    private static boolean bool(@NotNull final JsonObject object, @NotNull final String name) {
        final JsonValue value = object.find(name);
        if (value == null) {
            return false;
        }
        if (value instanceof JsonBoolean bool) {
            return bool.value();
        }
        throw new AssertionError("expected optional meta-model boolean at " + name);
    }

    /**
     * Appends one unescaped model-property segment for readable test failures.
     *
     * @param pointer parent pointer
     * @param segment child segment
     * @return child pointer text
     */
    @NotNull
    private static String child(@NotNull final String pointer, @NotNull final String segment) {
        return pointer + "/" + segment;
    }

    /**
     * Describes one effective structure property.
     *
     * @param name exact wire member name
     * @param optional whether the member may be absent
     * @param type meta-model type descriptor
     * @param since optional protocol-version text
     * @param deprecated whether the member is deprecated
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Property(@NotNull String name,
            boolean optional,
            @NotNull JsonValue type,
            @Nullable String since,
            boolean deprecated) {

        /**
         * Rejects null required components in trusted model data.
         *
         * @throws NullPointerException if {@code name} or {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Property {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
        }
    }
}
