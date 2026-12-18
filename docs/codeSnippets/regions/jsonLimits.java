final JsonLimits limits = JsonLimits.defaults()
        .withMaxDepth(128)
        .withMaxLength(1_048_576)
        .withDuplicateKeys(DuplicateKeyPolicy.LAST_WINS);
final JsonValue value = Json.read("{\"mode\":\"fast\",\"mode\":\"safe\"}", limits).valueOrThrow();
return Json.write(value);
