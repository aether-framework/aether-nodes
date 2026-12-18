final WasmModuleBuilder module = WasmModuleBuilder.create();
final TypeHandle counter = module.recGroup(group -> {
    final TypeHandle type = group.reserve("counter");
    group.define(type, true, List.of(), new StructType(List.of(new FieldType(
            new StorageType.Value(NumType.I32), Mutability.VAR))));
}).getFirst();
final RefType counterReference = new RefType(false, new HeapType.Indexed(counter));
final FuncHandle increment = module.function("increment",
        FuncType.of(List.of(), List.of(NumType.I32)), code -> {
            final Local local = code.newLocal(counterReference, "counter");
            code.i32Const(41).structNew(counter).localSet(local);
            code.localGet(local);
            code.localGet(local).structGet(counter, 0).i32Const(1).i32Add();
            code.structSet(counter, 0);
            code.localGet(local).structGet(counter, 0);
        });
module.exportFunction("increment", increment);
return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
