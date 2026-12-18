final WasmModuleBuilder module = WasmModuleBuilder.create();
final FuncType type = FuncType.of(List.of(NumType.I64, NumType.I64), List.of(NumType.I64));
final DeferredFunction sum = module.deferredFunction("sum", type);
module.exportFunction("sum", sum.handle());
sum.encode(code -> code.localGet(code.param(0)).numeric(NumericOp.I64_EQZ)
        .ifThenElse(BlockType.of(NumType.I64),
                done -> done.localGet(done.param(1)),
                next -> next.localGet(next.param(0)).i64Const(1).i64Sub()
                        .localGet(next.param(1)).localGet(next.param(0)).i64Add()
                        .returnCall(sum.handle())));
return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
