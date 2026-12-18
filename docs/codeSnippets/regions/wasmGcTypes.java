final StructType type = new StructType(List.of(
        new FieldType(new StorageType.Packed(PackedType.I8), Mutability.VAR),
        new FieldType(new StorageType.Value(RefType.ANYREF), Mutability.CONST)));
return type.toString();
