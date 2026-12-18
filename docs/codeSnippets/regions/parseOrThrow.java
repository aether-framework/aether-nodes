try {
    Json.parse("[1,]");
    return "valid";
} catch (final JsonSyntaxException exception) {
    final JsonError error = exception.error();
    return error.code().id() + " at " + error.offset();
}
