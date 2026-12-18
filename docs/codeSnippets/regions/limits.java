final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
sources.addRoot(SourceText.of("a", "1"));
try {
    sources.addRoot(SourceText.of("b", "2"));
} catch (final SourceLimitException exception) {
    return exception.limit();
}
throw new IllegalStateException("the configured source limit was not enforced");
