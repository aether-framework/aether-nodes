@NotNull
static UnitResult<Void> compileUnit(@NotNull final UnitContext<Void> context) {
    final Translation translation = translate(
            context.source(),
            context.unitId().path(),
            context.options().get(PACKAGE),
            context.diagnostics(),
            context.cancellation());
    if (translation == null) {
        return UnitResult.none();
    }
    final OutputPath javaFile = OutputPath.of(translation.javaPath());
    context.outputs().writeString(javaFile, translation.java().toString());
    context.outputs().writeString(
            OutputPath.of(translation.javaPath() + ".smap"),
            SmapWriter.write(
                    translation.holder() + ".java",
                    translation.java().sourceMap(),
                    context.sources(),
                    SmapOptions.defaults()));
    context.artifact(javaFile, OutputKind.SOURCE);
    if (context.options().get(SIZES_CLASS)) {
        emitSizesClass(
                context,
                translation.packageName() + "." + translation.holder() + "Sizes",
                translation.resolved());
    }
    return UnitResult.none();
}
