final WasmModuleBuilder module = WasmModuleBuilder.create();
final FuncHandle print = module.importFunction(
        "env", "print", FuncType.of(List.of(NumType.I64), List.of()));
final MemoryHandle memory = module.memory("memory", new MemoryType(Limits.of(1)));
module.activeData(memory, offset -> offset.i32Const(0), new byte[]{65});
final FuncHandle run = module.function("run", FuncType.empty(), code -> code
        .i32Const(0).memory(MemoryOp.I64_LOAD8_U, memory, new MemArg(0, 0)).call(print));
module.exportFunction("run", run);
return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
