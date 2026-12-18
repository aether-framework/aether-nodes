final WasmModuleBuilder module = WasmModuleBuilder.create();
final FuncHandle classify = module.function("classify",
        FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> {
            code.block(BlockType.empty(), rare -> rare
                    .localGet(rare.param(0)).branchHint(false).brIf(rare.breakLabel())
                    .i32Const(1).returnValue());
            code.i32Const(2);
        });
module.exportFunction("classify", classify);
return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
