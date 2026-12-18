final WasmModuleBuilder builder = WasmModuleBuilder.create();
final FuncHandle answer = builder.function(
        "answer", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.i32Const(42));
builder.exportFunction("answer", answer);
final DecodeResult result = WasmReader.read(builder.build().bytes(), WasmFeatures.wasm3());
final DecodedModule module = result.moduleOrThrow();
return result.isSuccess() + " " + module.exports().getFirst().name() + " " + module.functions().size();
