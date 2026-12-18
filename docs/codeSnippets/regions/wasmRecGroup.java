final WasmModuleBuilder module = WasmModuleBuilder.create();
final List<TypeHandle> types = module.recGroup(group -> {
    final TypeHandle object = group.reserve("object");
    final TypeHandle vtable = group.reserve("vtable");
    final TypeHandle method = group.reserve("method");
    group.define(object, false, List.of(), new StructType(List.of(new FieldType(
            new StorageType.Value(new RefType(false, new HeapType.Indexed(vtable))), Mutability.CONST))));
    group.define(vtable, false, List.of(), new StructType(List.of(new FieldType(
            new StorageType.Value(new RefType(false, new HeapType.Indexed(method))), Mutability.CONST))));
    group.define(method, true, List.of(), FuncType.of(
            List.of(new RefType(false, new HeapType.Indexed(object))), List.of(NumType.I32)));
});
final TypeHandle object = types.get(0);
final TypeHandle vtable = types.get(1);
final TypeHandle method = types.get(2);
final FuncHandle implementation = module.function(
        "impl", method, code -> code.localGet(code.param(0)).drop().i32Const(7));
final RefType vtableReference = new RefType(false, new HeapType.Indexed(vtable));
final GlobalHandle vtableGlobal = module.global(
        "vtable", new GlobalType(vtableReference, Mutability.CONST),
        init -> init.refFunc(implementation).structNew(vtable));
final FuncHandle dispatch = module.function(
        "dispatch", FuncType.of(List.of(), List.of(NumType.I32)),
        code -> code.globalGet(vtableGlobal).structNew(object)
                .globalGet(vtableGlobal).structGet(vtable, 0).callRef(method));
module.exportFunction("dispatch", dispatch);
return Integer.toString(module.build().size());
