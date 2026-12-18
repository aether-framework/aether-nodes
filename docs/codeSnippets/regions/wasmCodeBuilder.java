final WasmModuleBuilder module = WasmModuleBuilder.create();
final FuncHandle sum = module.function("sum",
        FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> {
            final Local n = code.param(0);
            final Local total = code.newLocal(NumType.I32, "total");
            code.block(BlockType.empty(), exit -> exit.loop(BlockType.empty(), again -> again
                    .localGet(n).i32Eqz().brIf(exit.breakLabel())
                    .localGet(total).localGet(n).i32Add().localSet(total)
                    .localGet(n).i32Const(1).i32Sub().localSet(n)
                    .br(again.breakLabel())));
            code.localGet(total);
        });
module.exportFunction("sum", sum);
return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
