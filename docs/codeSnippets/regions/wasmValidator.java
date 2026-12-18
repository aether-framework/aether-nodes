final WasmModuleBuilder builder = WasmModuleBuilder.create();
final FuncHandle answer = builder.function(
        "answer", FuncType.of(List.of(), List.of(NumType.I32)), code -> code.i32Const(42));
builder.exportFunction("answer", answer);
final DecodedModule module = WasmReader.read(builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
final List<WasmProblem> problems = WasmValidator.validate(module, WasmFeatures.wasm3());
final boolean valid = problems.stream().noneMatch(
        problem -> problem.severity() == de.splatgames.aether.nodes.diagnostic.Severity.ERROR);
return problems.isEmpty() + " " + valid;
