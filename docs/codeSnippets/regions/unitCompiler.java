final UnitCompiler<Void> compiler = context -> {
    final de.splatgames.aether.nodes.driver.output.OutputPath output =
            de.splatgames.aether.nodes.driver.output.OutputPath.of(context.unitId().path() + ".txt");
    context.outputs().writeString(output, context.source().text().asString());
    context.artifact(output, de.splatgames.aether.nodes.driver.output.OutputKind.SOURCE);
    return UnitResult.none();
};
return compiler;
