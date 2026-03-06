package com.scrooge.clientservice.service;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Registry of country-specific validation rules used by client payload validation.
 */
final class CountryValidationRules {

    private static final Map<String, CountryRule> RULES_BY_ALIAS = initRulesByAlias();

    private CountryValidationRules() {
    }

    static Optional<CountryRule> find(String countryInput) {
        if (countryInput == null || countryInput.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(RULES_BY_ALIAS.get(normalize(countryInput)));
    }

    static String supportedCountriesSummary() {
        return "SG, MY, ID, TH, PH, VN, IN, AU, US, CA, GB";
    }

    private static Map<String, CountryRule> initRulesByAlias() {
        Map<String, CountryRule> map = new HashMap<>();

        register(map, new CountryRule("SG", "65", Pattern.compile("^\\d{6}$"), "6 digits"),
                "SG", "Singapore", "Republic of Singapore");
        register(map, new CountryRule("MY", "60", Pattern.compile("^\\d{5}$"), "5 digits"),
                "MY", "Malaysia");
        register(map, new CountryRule("ID", "62", Pattern.compile("^\\d{5}$"), "5 digits"),
                "ID", "Indonesia");
        register(map, new CountryRule("TH", "66", Pattern.compile("^\\d{5}$"), "5 digits"),
                "TH", "Thailand");
        register(map, new CountryRule("PH", "63", Pattern.compile("^\\d{4}$"), "4 digits"),
                "PH", "Philippines");
        register(map, new CountryRule("VN", "84", Pattern.compile("^\\d{6}$"), "6 digits"),
                "VN", "Vietnam");
        register(map, new CountryRule("IN", "91", Pattern.compile("^\\d{6}$"), "6 digits"),
                "IN", "India");
        register(map, new CountryRule("AU", "61", Pattern.compile("^\\d{4}$"), "4 digits"),
                "AU", "Australia");
        register(map, new CountryRule("US", "1", Pattern.compile("^\\d{5}(?:-\\d{4})?$"), "5 digits or ZIP+4"),
                "US", "USA", "United States", "United States of America");
        register(map, new CountryRule("CA", "1",
                        Pattern.compile("^[ABCEGHJ-NPRSTVXY]\\d[ABCEGHJ-NPRSTV-Z][ -]?\\d[ABCEGHJ-NPRSTV-Z]\\d$",
                                Pattern.CASE_INSENSITIVE),
                        "A1A 1A1"),
                "CA", "Canada");
        register(map, new CountryRule("GB", "44",
                        Pattern.compile(
                                "^(GIR\\s?0AA|(?:(?:[A-PR-UWYZ][0-9][0-9]?)|(?:[A-PR-UWYZ][A-HK-Y][0-9][0-9]?)|(?:[A-PR-UWYZ][0-9][A-HJKPSTUW])|(?:[A-PR-UWYZ][A-HK-Y][0-9][ABEHMNPRVWXY]))\\s?[0-9][ABD-HJLNP-UW-Z]{2})$",
                                Pattern.CASE_INSENSITIVE),
                        "UK postcode format (for example SW1A 1AA)"),
                "GB", "UK", "United Kingdom", "Great Britain");

        return Map.copyOf(map);
    }

    private static void register(Map<String, CountryRule> map, CountryRule rule, String... aliases) {
        for (String alias : aliases) {
            map.put(normalize(alias), rule);
        }
    }

    private static String normalize(String raw) {
        return raw.trim()
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", " ")
                .trim();
    }

    record CountryRule(String iso2, String dialingCode, Pattern postalPattern, String postalFormatDescription) {
    }
}

