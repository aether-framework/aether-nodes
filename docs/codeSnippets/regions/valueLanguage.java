final LanguageResult<Long> result = VALUES.parseValue(
        "1 + 2", ValueGrammar::new, ValueGrammar::expression);
return result.valueOrThrow();
