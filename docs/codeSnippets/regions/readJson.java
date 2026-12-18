final JsonParseResult result = Json.read("{\"host\":\"example.org\",\"port\":8080}");
if (result.error() != null) {
    return "invalid configuration: " + result.error().message().toPlainString();
}
if (result.valueOrThrow() instanceof JsonObject config && config.find("port") instanceof JsonNumber port) {
    return "port " + port.intValueExact();
}
return "no port";
