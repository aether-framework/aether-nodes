final CompilerIdentity identity = new CompilerIdentity(
        "calc", "1.0.0", Digest.of(new byte[] {1}));
final CompilerDriver driver = CompilerDriver.builder(identity)
        .options(OptionSet.standard())
        .sources(InputScanner.extensions(".calc"))
        .compiler(DriverSnippets::compile, null)
        .keyMaterial((options, key) -> key.put("dialect", "strict"))
        .output((options, directory) -> OutputTarget.directory(directory.resolve("out")))
        .cache((options, directory) -> BuildCache.inMemory(0))
        .build();
