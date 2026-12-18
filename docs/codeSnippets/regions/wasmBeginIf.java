final WasmModuleBuilder module = WasmModuleBuilder.create();
final FuncType binary = FuncType.of(List.of(NumType.I32, NumType.I32), List.of(NumType.I32));
final FuncHandle max = module.function("max", binary, code -> {
    code.localGet(code.param(0)).localGet(code.param(1)).numeric(NumericOp.I32_GT_S);
    code.beginIf(BlockType.of(NumType.I32));
    code.localGet(code.param(0));
    code.elseBranch();
    code.localGet(code.param(1));
    code.end();
});
module.exportFunction("max", max);
return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
