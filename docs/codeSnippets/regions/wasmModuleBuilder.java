final WasmModuleBuilder module = WasmModuleBuilder.create();
final GlobalHandle answer = module.global("answer",
        new GlobalType(NumType.I32, Mutability.CONST), init -> init.i32Const(42));
module.exportGlobal("answer", answer);
return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
