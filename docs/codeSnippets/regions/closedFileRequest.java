server.request("tiny/lastLine", LineCountParams.CODEC, JsonCodecs.INT, (params, context) -> {
    final FileId file = context.fileOf(params.uri());
    final PositionConverter positions = file == null ? null : context.positions(file);
    if (positions == null) {
        return null;
    }
    final int line = positions.toPosition(positions.text().length()).line();
    if (!context.changedOnDisk(List.of(file)).isEmpty()) {
        throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
    }
    return line;
});
