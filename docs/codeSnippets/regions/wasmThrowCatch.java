final WasmModuleBuilder module = WasmModuleBuilder.create();
final TagHandle failure = module.tag("failure", FuncType.of(List.of(NumType.I32), List.of()));
final FuncHandle check = module.function("check",
        FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> code
                .block(BlockType.of(NumType.I32), caught -> caught
                        .tryTable(BlockType.empty(),
                                List.of(new Catch.Tag(failure, caught.breakLabel())),
                                body -> body.localGet(body.param(0)).throwTag(failure))
                        .i32Const(0)));
module.exportFunction("check", check);
return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
