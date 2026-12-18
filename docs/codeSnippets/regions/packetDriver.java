@NotNull
public static CompilerDriver driver() {
    return CompilerDriver.builder(CompilerIdentity.of("packets", "1.0.0", PacketCompiler.class))
            .options(OptionSet.builder()
                    .addAll(OptionSet.standard())
                    .add(PACKAGE)
                    .add(SIZES_CLASS)
                    .build())
            .sources(InputScanner.extensions(".packets"))
            .<Void>compiler(PacketCompiler::compileUnit, null)
            .output((options, workingDirectory) -> OutputTarget.directory(
                    workingDirectory.resolve(options.get(StandardOptions.OUTPUT))))
            .cache(BuildCacheFactory.standard())
            .codes(CODES)
            .build();
}
