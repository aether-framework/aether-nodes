return WorkerSpec.java()
        .classPath(ClassPath.current())
        .limits(IsolationLimits.defaults().withHeapBytes(512L << 20))
        .jvmFlags("-XX:+UseSerialGC")
        .build();
