final WasmModuleBuilder module = WasmModuleBuilder.create();
try {
    module.function("broken", FuncType.empty(), code -> code.i32Const(1).i32Add());
    throw new IllegalStateException("the invalid body was accepted");
} catch (final WasmBuildException failure) {
    return failure.getMessage();
}
