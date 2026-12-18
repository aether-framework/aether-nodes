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

package de.splatgames.aether.nodes.wasm.text;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.code.BlockType;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedType;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Renders the finite WebAssembly type vocabulary without following type references recursively.
 *
 * <p>Indexed heap types are leaves resolved through their module index and optional precomputed identifier. Every
 * method is deterministic and bounded by the flat type value supplied by the caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WatTypes {

    /**
     * Prevents construction of the static namespace.
     */
    private WatTypes() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders a value type.
     *
     * @param type decoded value type
     * @param module owning module for indexed heap types
     * @param typeIdentifiers optional identifiers by existing type index
     * @return valid text-format type spelling
     */
    @NotNull
    static String value(@NotNull final ValType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        return switch (type) {
            case final RefType reference -> reference(reference, module, typeIdentifiers);
            case ValType.Bottom.INSTANCE -> throw new AssertionError("bottom cannot occur in a decoded declaration");
            default -> type.toString();
        };
    }

    /**
     * Renders a reference type, using a standard shorthand when available.
     *
     * @param type reference type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @return text-format reference type
     */
    @NotNull
    static String reference(@NotNull final RefType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        if (type.nullable() && type.heapType() instanceof final AbsHeapType absolute) {
            final String shorthand = shorthand(absolute);
            if (shorthand != null) {
                return shorthand;
            }
        }
        return "(ref " + (type.nullable() ? "null " : "")
                + heap(type.heapType(), module, typeIdentifiers) + ')';
    }

    /**
     * Renders a heap type without recursively rendering its definition.
     *
     * @param type abstract or indexed heap type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @return abstract keyword or type reference
     */
    @NotNull
    static String heap(@NotNull final HeapType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        return switch (type) {
            case final AbsHeapType absolute -> absolute.toString();
            case final HeapType.Indexed indexed -> typeReference(
                    module.typeIndex(indexed.type()), typeIdentifiers);
        };
    }

    /**
     * Renders one block type after the instruction mnemonic.
     *
     * @param type decoded block type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @return empty text or one leading-space clause
     */
    @NotNull
    static String block(@NotNull final BlockType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        return switch (type) {
            case BlockType.Empty.INSTANCE -> "";
            case final BlockType.Single single -> " (result "
                    + value(single.type(), module, typeIdentifiers) + ')';
            case final BlockType.Typed typed -> " (type "
                    + typeReference(module.typeIndex(typed.type()), typeIdentifiers) + ')';
        };
    }

    /**
     * Renders one complete decoded defined type body, including a subtype wrapper when required.
     *
     * @param type decoded defined type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @return type body suitable after a {@code (type ...} prefix
     */
    @NotNull
    static String defined(@NotNull final DecodedType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        return defined(type, module, typeIdentifiers, () -> {
        });
    }

    /**
     * Renders one complete decoded defined type body while charging every repeated component.
     *
     * @param type decoded defined type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by existing type index
     * @param charge action invoked once per supertype, field, parameter and result
     * @return type body suitable after a {@code (type ...} prefix
     */
    @NotNull
    static String defined(@NotNull final DecodedType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) {
        final String composite = composite(type.composite(), module, typeIdentifiers, charge);
        if (type.isFinal() && type.supertypes().isEmpty()) {
            return composite;
        }
        final StringBuilder result = new StringBuilder("(sub");
        if (type.isFinal()) {
            result.append(" final");
        }
        for (final TypeHandle supertype : type.supertypes()) {
            charge.run();
            result.append(' ').append(typeReference(module.typeIndex(supertype), typeIdentifiers));
        }
        return result.append(' ').append(composite).append(')').toString();
    }

    /**
     * Renders one function, structure or array composite.
     *
     * @param type composite type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @return complete parenthesized composite
     */
    @NotNull
    static String composite(@NotNull final CompositeType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        return composite(type, module, typeIdentifiers, () -> {
        });
    }

    /**
     * Renders one composite while charging every repeated value or field.
     *
     * @param type composite type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by existing type index
     * @param charge action invoked once per field, parameter and result
     * @return complete parenthesized composite
     */
    @NotNull
    static String composite(@NotNull final CompositeType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) {
        return switch (type) {
            case final FuncType function -> function(function, module, typeIdentifiers, charge);
            case final StructType structure -> structure(structure, module, typeIdentifiers, charge);
            case final ArrayType array -> "(array " + field(array.element(), module, typeIdentifiers) + ')';
        };
    }

    /**
     * Renders function parameters and results in grouped type-use form.
     *
     * @param type function type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @return complete function type
     */
    @NotNull
    static String function(@NotNull final FuncType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        return function(type, module, typeIdentifiers, () -> {
        });
    }

    /**
     * Renders function parameters and results while charging every value.
     *
     * @param type function type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @param charge action invoked once per parameter and result
     * @return complete function type
     */
    @NotNull
    static String function(@NotNull final FuncType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) {
        final StringBuilder result = new StringBuilder("(func");
        appendValues(result, "param", type.params(), module, typeIdentifiers, charge);
        appendValues(result, "result", type.results(), module, typeIdentifiers, charge);
        return result.append(')').toString();
    }

    /**
     * Streams one complete decoded defined type body without accumulating its fields or values.
     *
     * @param out text destination
     * @param type decoded defined type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by existing type index
     * @param charge action invoked once per supertype, field, parameter and result
     * @throws IOException if output fails
     */
    static void appendDefined(@NotNull final Appendable out,
            @NotNull final DecodedType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) throws IOException {
        if (type.isFinal() && type.supertypes().isEmpty()) {
            appendComposite(out, type.composite(), module, typeIdentifiers, charge);
            return;
        }
        out.append("(sub");
        if (type.isFinal()) {
            out.append(" final");
        }
        for (final TypeHandle supertype : type.supertypes()) {
            charge.run();
            out.append(' ').append(typeReference(module.typeIndex(supertype), typeIdentifiers));
        }
        out.append(' ');
        appendComposite(out, type.composite(), module, typeIdentifiers, charge);
        out.append(')');
    }

    /**
     * Streams one function, structure or array composite.
     *
     * @param out text destination
     * @param type composite type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by existing type index
     * @param charge action invoked once per field, parameter and result
     * @throws IOException if output fails
     */
    private static void appendComposite(@NotNull final Appendable out,
            @NotNull final CompositeType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) throws IOException {
        switch (type) {
            case final FuncType function -> appendFunction(out, function, module, typeIdentifiers, charge);
            case final StructType structure -> appendStructure(out, structure, module, typeIdentifiers, charge);
            case final ArrayType array -> out.append("(array ")
                    .append(field(array.element(), module, typeIdentifiers)).append(')');
        }
    }

    /**
     * Streams a function type's parameter and result clauses.
     *
     * @param out text destination
     * @param type function type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by existing type index
     * @param charge action invoked once per parameter and result
     * @throws IOException if output fails
     */
    private static void appendFunction(@NotNull final Appendable out,
            @NotNull final FuncType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) throws IOException {
        out.append("(func");
        appendValues(out, "param", type.params(), module, typeIdentifiers, charge);
        appendValues(out, "result", type.results(), module, typeIdentifiers, charge);
        out.append(')');
    }

    /**
     * Streams a structure's field clauses.
     *
     * @param out text destination
     * @param type structure type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by existing type index
     * @param charge action invoked once per field
     * @throws IOException if output fails
     */
    private static void appendStructure(@NotNull final Appendable out,
            @NotNull final StructType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) throws IOException {
        out.append("(struct");
        for (final FieldType field : type.fields()) {
            charge.run();
            out.append(" (field ").append(field(field, module, typeIdentifiers)).append(')');
        }
        out.append(')');
    }

    /**
     * Appends one non-empty value-type clause to a streaming destination.
     *
     * @param out text destination
     * @param keyword clause keyword
     * @param values ordered values
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @param charge action invoked once per value
     * @throws IOException if output fails
     */
    private static void appendValues(@NotNull final Appendable out,
            @NotNull final String keyword,
            @NotNull final java.util.List<ValType> values,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) throws IOException {
        if (values.isEmpty()) {
            return;
        }
        out.append(" (").append(keyword);
        for (final ValType value : values) {
            charge.run();
            out.append(' ').append(value(value, module, typeIdentifiers));
        }
        out.append(')');
    }

    /**
     * Renders one global declaration type.
     *
     * @param type global type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @return value type or mutable wrapper
     */
    @NotNull
    static String global(@NotNull final GlobalType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        final String value = value(type.type(), module, typeIdentifiers);
        return type.mutability() == Mutability.VAR ? "(mut " + value + ')' : value;
    }

    /**
     * Renders address width and unsigned min/max limits.
     *
     * @param limits limits value
     * @return flat text-format limits
     */
    @NotNull
    static String limits(@NotNull final Limits limits) {
        final StringBuilder result = new StringBuilder();
        if (limits.address() == AddressType.I64) {
            result.append("i64 ");
        }
        result.append(Long.toUnsignedString(limits.min()));
        final Long maximum = limits.max();
        if (maximum != null) {
            result.append(' ').append(Long.toUnsignedString(maximum));
        }
        return result.toString();
    }

    /**
     * Resolves an optional identifier or unsigned numeric type index.
     *
     * @param index raw type index
     * @param identifiers optional identifiers by existing index
     * @return identifier or unsigned decimal index
     */
    @NotNull
    static String typeReference(final long index, @NotNull final String @NotNull [] identifiers) {
        if (index >= 0 && index < identifiers.length && identifiers[(int) index] != null) {
            return identifiers[(int) index];
        }
        return Long.toUnsignedString(index);
    }

    /**
     * Renders one structure composite.
     *
     * @param type structure type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @param charge action invoked once per field
     * @return complete structure type
     */
    @NotNull
    private static String structure(@NotNull final StructType type,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) {
        final StringBuilder result = new StringBuilder("(struct");
        for (final FieldType field : type.fields()) {
            charge.run();
            result.append(" (field ").append(field(field, module, typeIdentifiers)).append(')');
        }
        return result.append(')').toString();
    }

    /**
     * Renders mutable or immutable field storage.
     *
     * @param field field type
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @return field storage text
     */
    @NotNull
    private static String field(@NotNull final FieldType field,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers) {
        final String storage = switch (field.storage()) {
            case final StorageType.Value value -> value(value.type(), module, typeIdentifiers);
            case final StorageType.Packed packed -> packed.type().toString();
        };
        return field.mutability() == Mutability.VAR ? "(mut " + storage + ')' : storage;
    }

    /**
     * Appends one non-empty value-type clause.
     *
     * @param out destination
     * @param keyword clause keyword
     * @param values ordered values
     * @param module owning module
     * @param typeIdentifiers optional identifiers by type index
     * @param charge action invoked once per value
     */
    private static void appendValues(@NotNull final StringBuilder out,
            @NotNull final String keyword,
            @NotNull final java.util.List<ValType> values,
            @NotNull final DecodedModule module,
            @NotNull final String @NotNull [] typeIdentifiers,
            @NotNull final Runnable charge) {
        if (values.isEmpty()) {
            return;
        }
        out.append(" (").append(keyword);
        for (final ValType value : values) {
            charge.run();
            out.append(' ').append(value(value, module, typeIdentifiers));
        }
        out.append(')');
    }

    /**
     * Returns the text shorthand for one nullable abstract reference.
     *
     * @param type abstract heap type
     * @return shorthand or {@code null} when no shorthand exists
     */
    @Nullable
    private static String shorthand(@NotNull final AbsHeapType type) {
        return switch (type) {
            case FUNC -> "funcref";
            case EXTERN -> "externref";
            case ANY -> "anyref";
            case EQ -> "eqref";
            case I31 -> "i31ref";
            case STRUCT -> "structref";
            case ARRAY -> "arrayref";
            case NONE -> "nullref";
            case NOFUNC -> "nullfuncref";
            case NOEXTERN -> "nullexternref";
            case EXN -> "exnref";
            case NOEXN -> "nullexnref";
        };
    }
}
