final JsonCodec<Level> levels = JsonCodecs.stringEnum(Level.class,
        level -> level.name().toLowerCase(Locale.ROOT));
final JsonObject object = JsonFields.requireObject(Json.parse("{\"levels\":[\"low\",\"urgent\"]}"));
try {
    return JsonFields.require(object, "levels", JsonCodecs.listOf(levels)).toString();
} catch (final JsonDecodeException failure) {
    return failure.getMessage();
}
