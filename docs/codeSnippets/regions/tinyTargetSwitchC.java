case C -> {
    final OutputPath output = OutputPath.of(stem + ".c");
    context.outputs().writeString(
            output,
            TinyC.emit(lowered, context.source(), context.unitId().toWire()).toString());
    context.artifact(output, OutputKind.SOURCE);
}
