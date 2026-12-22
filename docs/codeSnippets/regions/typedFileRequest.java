server.request("tiny/firstWord", LineCountParams.CODEC, JsonCodecs.STRING, (params, context) -> {
    final FileId file = context.fileOf(params.uri());
    return file == null ? null : context.inFile(file, features -> {
        final SyntaxToken first = features.syntax().tree().root().firstToken();
        return first == null ? null : first.text();
    });
});
