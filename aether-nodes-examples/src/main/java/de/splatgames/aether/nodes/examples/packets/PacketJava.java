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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.literal.JavaLiterals;
import de.splatgames.aether.nodes.emit.literal.JavaNames;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Builtin;
import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.FieldType;
import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Nested;
import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Poison;
import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Resolved;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Field;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Layout;

/**
 * Emits readable Java records and source mappings from resolved packet layouts.
 *
 * <p>Every generated type is nested under a holder suffixed with {@code Packets}. Directory segments from the unit path
 * extend the configured base package, preventing equal stems in different directories from claiming the same output.
 * A directory segment that could equal a holder name gains a package marker, preventing a type from clashing with a
 * subpackage. Two files in one directory whose stems differ only in their first character's case may still collide.
 * Nested reads qualify their record type through the holder so generated static members cannot shadow a source type
 * name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PacketJava {

    /**
     * Prevents construction of the stateless Java backend.
     */
    private PacketJava() {
    }

    /**
     * Derives an escaped holder name from the last unit-path segment.
     *
     * @param unitPath root-relative slash-separated unit path
     * @return escaped stem with its first character upper-cased and {@code Packets} appended
     * @throws NullPointerException if {@code unitPath} is {@code null}
     */
    @NotNull
    static String holderName(@NotNull final String unitPath) {
        Objects.requireNonNull(unitPath, "unitPath");
        final int slash = unitPath.lastIndexOf('/');
        final int dot = unitPath.lastIndexOf('.');
        final int end = dot > slash ? dot : unitPath.length();
        final String stem = unitPath.substring(slash + 1, end);
        final String titled = stem.isEmpty()
                ? ""
                : Character.toUpperCase(stem.charAt(0)) + stem.substring(1);
        return JavaNames.identifier(titled + "Packets");
    }

    /**
     * Extends a base package with escaped unit-directory segments.
     *
     * <p>A segment ending in {@code Packets} gains a {@code $package} marker because every holder name has that suffix.
     * The marker prevents a generated holder in the parent package from clashing with the child package.
     *
     * @param base validated base Java package
     * @param unitPath root-relative slash-separated unit path
     * @return generated package name unique to the unit directory and holder names
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String packageName(@NotNull final String base, @NotNull final String unitPath) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(unitPath, "unitPath");
        final int slash = unitPath.lastIndexOf('/');
        if (slash < 0) {
            return base;
        }
        final StringBuilder result = new StringBuilder(base);
        final String directory = unitPath.substring(0, slash);
        for (final String segment : directory.split("/", -1)) {
            final String escaped = JavaNames.identifier(segment);
            final String packageSegment = escaped.endsWith("Packets") ? escaped + "$package" : escaped;
            result.append('.').append(packageSegment);
        }
        return result.toString();
    }

    /**
     * Emits one holder containing a nested Java record for every resolved layout.
     *
     * @param packageName generated Java package
     * @param holder escaped holder simple name
     * @param resolved completely resolved layouts and fixed sizes
     * @return writer containing LF-terminated Java and exact field mappings
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a poisoned field reaches emission
     */
    @NotNull
    static CodeWriter emit(@NotNull final String packageName, @NotNull final String holder,
                           @NotNull final Resolved resolved) {
        Objects.requireNonNull(packageName, "packageName");
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(resolved, "resolved");
        final CodeWriter out = CodeWriter.create();
        out.line("package " + packageName + ";").newline();
        out.line("public final class " + holder + " {").indent();
        out.line("private " + holder + "() {").indent().dedent().line("}");
        for (final Layout layout : resolved.layouts()) {
            // @formatter:off
            // @start region="packetJavaRecordHead"
            final String type = JavaNames.identifier(layout.name().text());
            final List<FieldType> fieldTypes = resolved.fields().get(layout);
            out.newline();
            try (final var _ = out.mapped(layout.nameSpan(), layout.name().text())) {
                out.line("public record " + type + "(" + components(layout, fieldTypes) + ") {");
            }
            out.indent();
            if (layout.packet()) {
                out.line("public static final int ID = " + JavaLiterals.intLiteral(layout.packetId()) + ";");
            }
            out.line("public static final int FIXED_SIZE = " + resolved.sizes().get(layout) + ";");
            // @end
            // @formatter:on
            out.newline();
            emitWrite(out, layout, fieldTypes);
            out.newline();
            emitRead(out, holder, layout, fieldTypes);
            out.dedent().line("}");
        }
        out.dedent().line("}");
        return out;
    }

    /**
     * Renders the comma-separated record component list.
     *
     * @param layout source layout
     * @param types resolved field types aligned with the layout fields
     * @return generated component declaration list
     */
    @NotNull
    private static String components(@NotNull final Layout layout, @NotNull final List<FieldType> types) {
        final List<String> components = new ArrayList<>(layout.fields().size());
        for (int index = 0; index < layout.fields().size(); index++) {
            final Field field = layout.fields().get(index);
            components.add(javaType(types.get(index)) + " " + JavaNames.identifier(field.name().text()));
        }
        return String.join(", ", components);
    }

    /**
     * Emits the instance writer using relative buffer operations in declaration order.
     *
     * @param out destination writer
     * @param layout source layout
     * @param types resolved field types aligned with source fields
     * @throws IllegalStateException if a field type is poison or an unknown builtin
     */
    private static void emitWrite(@NotNull final CodeWriter out, @NotNull final Layout layout,
                                  @NotNull final List<FieldType> types) {
        out.line("public void write(final java.nio.ByteBuffer out) {").indent();
        for (int index = 0; index < layout.fields().size(); index++) {
            final Field field = layout.fields().get(index);
            final String name = JavaNames.identifier(field.name().text());
            final String statement = switch (types.get(index)) {
                case Builtin builtin -> switch (builtin.name()) {
                    case "u8" -> "out.put((byte) this." + name + ");";
                    case "u16" -> "out.putShort((short) this." + name + ");";
                    case "i32" -> "out.putInt(this." + name + ");";
                    case "i64" -> "out.putLong(this." + name + ");";
                    default -> throw new IllegalStateException("unknown builtin type: " + builtin.name());
                };
                case Nested _ -> "this." + name + ".write(out);";
                case Poison _ -> throw poisoned();
            };
            try (final var _ = out.mapped(field.nameSpan(), field.name().text())) {
                out.line(statement);
            }
        }
        out.dedent().line("}");
    }

    /**
     * Emits the static reader using relative buffer operations in declaration order.
     *
     * @param out destination writer
     * @param holder generated holder simple name qualifying nested type reads
     * @param layout source layout
     * @param types resolved field types aligned with source fields
     */
    private static void emitRead(@NotNull final CodeWriter out, @NotNull final String holder,
                                 @NotNull final Layout layout, @NotNull final List<FieldType> types) {
        final String type = JavaNames.identifier(layout.name().text());
        out.line("public static " + type + " read(final java.nio.ByteBuffer in) {").indent();
        if (layout.fields().isEmpty()) {
            out.line("return new " + type + "();");
        } else {
            out.line("return new " + type + "(").indent().indent();
            for (int index = 0; index < layout.fields().size(); index++) {
                final Field field = layout.fields().get(index);
                final String suffix = index + 1 == layout.fields().size() ? ");" : ",";
                final String expression = readExpression(holder, types.get(index));
                try (final var _ = out.mapped(field.nameSpan(), field.name().text())) {
                    out.line(expression + suffix);
                }
            }
            out.dedent().dedent();
        }
        out.dedent().line("}");
    }

    /**
     * Selects the generated Java component type for one resolved field type.
     *
     * @param type resolved field type
     * @return primitive Java name or escaped nested-record name
     * @throws IllegalStateException if {@code type} is poison
     */
    @NotNull
    private static String javaType(@NotNull final FieldType type) {
        return switch (type) {
            case Builtin builtin -> builtin.javaType();
            case Nested nested -> JavaNames.identifier(nested.target().name().text());
            case Poison _ -> throw poisoned();
        };
    }

    /**
     * Selects the generated relative read expression for one resolved field type.
     *
     * @param holder generated holder simple name qualifying nested type reads
     * @param type resolved field type
     * @return Java expression consuming the field from {@code in}
     * @throws IllegalStateException if {@code type} is poison or an unknown builtin
     */
    @NotNull
    private static String readExpression(@NotNull final String holder, @NotNull final FieldType type) {
        return switch (type) {
            case Builtin builtin -> switch (builtin.name()) {
                case "u8" -> "in.get() & 0xFF";
                case "u16" -> "in.getShort() & 0xFFFF";
                case "i32" -> "in.getInt()";
                case "i64" -> "in.getLong()";
                default -> throw new IllegalStateException("unknown builtin type: " + builtin.name());
            };
            case Nested nested -> holder + "." + JavaNames.identifier(nested.target().name().text()) + ".read(in)";
            case Poison _ -> throw poisoned();
        };
    }

    /**
     * Creates the invariant failure shared by every poison-emission branch.
     *
     * @return invariant failure naming the broken phase boundary
     */
    @NotNull
    private static IllegalStateException poisoned() {
        return new IllegalStateException("poisoned layouts are never emitted");
    }
}
