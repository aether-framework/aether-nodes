final byte[] type = UncheckedModuleWriter.fragment()
        .u32(1).u8(0x60).u32(0).u32(0).toBytes();
final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(7).toBytes();
final byte[] bytes = UncheckedModuleWriter.create()
        .section(1, type)
        .section(3, function)
        .toBytes();
final DecodeResult result = WasmReader.read(bytes, WasmFeatures.wasm3());
final WasmProblem error = Objects.requireNonNull(result.findError(), "error");
return HexFormat.of().formatHex(bytes) + " "
        + result.isSuccess() + " " + error.code().id();
