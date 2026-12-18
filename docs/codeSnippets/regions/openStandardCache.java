try (BuildCache cache = BuildCacheFactory.standard().open(OptionSet.standard()
        .defaults()
        .with(StandardOptions.CACHE_DIR, Path.of("build-cache")), workingDirectory)) {
    return cache.stats().toString();
}
