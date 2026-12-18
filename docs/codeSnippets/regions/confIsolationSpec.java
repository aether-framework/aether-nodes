@NotNull
public static WorkerSpec.Builder spec() {
    return WorkerSpec.java()
            .classPath(ClassPath.containing(
                    ConfScriptTask.class,
                    WorkerMain.class,
                    JsonValue.class,
                    Language.class,
                    Evaluator.class))
            .jvmFlags("-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1");
}
