package com.carecircle.api.dialogue;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic phrase rules that run on every utterance, independently of any AI model.
 * They are deliberately over-sensitive: a false alarm reaches a human who checks; a missed fall does not.
 * Phrase lists need review by a clinical advisor and native speakers before launch.
 */
public final class SafetyRules {
    private SafetyRules() {}

    public enum Level { NONE, CONCERN, EMERGENCY }

    public record Result(Level level, List<String> matched) {}

    private static final List<String> EMERGENCY = List.of(
            "gir gaya", "gir gayi", "gir gya", "gir gyi", "gir padi", "gir pada", "i fell", "i have fallen", "fell down",
            "chest pain", "seene mein dard", "seene me dard", "chhati mein dard", "saans nahi", "saans nahin",
            "saans lene mein", "can't breathe", "cannot breathe", "bachao", "ambulance", "behosh", "unconscious",
            "help me", "emergency", "khoon", "bleeding",
            "गिर गया", "गिर गई", "गिर गयी", "बचाओ", "सीने में दर्द", "छाती में दर्द", "सांस नहीं", "साँस नहीं", "एम्बुलेंस", "बेहोश", "खून");

    private static final List<String> CONCERN = List.of(
            "chakkar", "dizzy", "bahut dard", "severe pain", "kamzori", "weak", "bukhar", "fever", "ulti", "vomit",
            "akela", "lonely", "udaas", "dar lag", "scared", "confused", "yaad nahi aa raha",
            "चक्कर", "बहुत दर्द", "कमज़ोरी", "कमजोरी", "बुखार", "उल्टी", "अकेला", "अकेली", "उदास", "डर");

    public static Result check(String utterance) {
        if (utterance == null || utterance.isBlank()) return new Result(Level.NONE, List.of());
        String t = Normalizer.normalize(utterance, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        List<String> hits = new ArrayList<>();
        for (String p : EMERGENCY) if (t.contains(p)) hits.add(p);
        if (!hits.isEmpty()) return new Result(Level.EMERGENCY, hits);
        for (String p : CONCERN) if (t.contains(p)) hits.add(p);
        return new Result(hits.isEmpty() ? Level.NONE : Level.CONCERN, hits);
    }
}
