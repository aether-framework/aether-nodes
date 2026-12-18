@NotNull
public static CompilerDriver driver() {
    return CompilerDriver.builder(CompilerIdentity.of("tiny", "0.1.0", TinyCompiler.class))
            .options(OptionSet.builder()
                    .addAll(OptionSet.standard())
                    .add(TARGET)
                    .build())
            .sources(InputScanner.extensions(".tiny"))
            .<Void>compiler(TinyCompiler::compileUnit, null)
            .output((options, workingDirectory) -> OutputTarget.directory(
                    workingDirectory.resolve(options.get(StandardOptions.OUTPUT))))
            .cache(BuildCacheFactory.standard())
            .keyMaterial((options, key) -> {
                if (options.get(TARGET) == Target.NATIVE) {
                    key.put("c-compiler", CThroughToolchain.compilerFingerprint());
                }
            })
            .codes(CODES)
            .build();
}
