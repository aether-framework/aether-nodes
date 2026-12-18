return WorkerSpec.java().classPath(ClassPath.current())
        .aotCache(AotCache.managed(cacheDirectory)).build();
