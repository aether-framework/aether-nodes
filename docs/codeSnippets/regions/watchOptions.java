final WatchOptions watch = WatchOptions.defaults()
        .withDebounce(Duration.ofMillis(100))
        .withIgnored(List.of("**" + "/*~", "**" + "/generated/**"));
final CompilerDriver driver = CompilerDriver.builder(identity)
        .sources(InputScanner.extensions(".calc"))
        .compiler(DriverSnippets::compile, null)
        .watchOptions(watch)
        .build();
