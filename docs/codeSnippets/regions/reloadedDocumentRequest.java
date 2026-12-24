server.request("tiny/documentReloaded", LineCountParams.CODEC, JsonCodecs.RAW, (params, context) -> {
    final FileId file = context.fileOf(params.uri());
    if (file != null) {
        context.documentVersionDiverged(file);
    }
    return null;
});
