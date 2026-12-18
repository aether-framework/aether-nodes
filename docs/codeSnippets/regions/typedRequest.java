server.request("tiny/lineCount", LineCountParams.CODEC, JsonCodecs.INT, (params, context) -> {
    final FileId file = context.fileOf(params.uri());
    final PositionConverter positions = file == null ? null : context.positions(file);
    return positions == null ? 0 : positions.text().lines().lineCount();
});
