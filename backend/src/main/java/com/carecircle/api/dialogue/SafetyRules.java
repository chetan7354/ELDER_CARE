package com.carecircle.api.dialogue;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic phrase rules that run on every utterance, independently of any AI model.
 * They are deliberately over-sensitive: a false alarm reaches a human who checks; a missed fall does not.
 * Phrase lists need review by a clinical advisor and native speakers before launch.
 */
public final class SafetyRules {
    private SafetyRules() {}

    public enum Level { NONE, CONCERN, EMERGENCY }

    /**
     * @param matched  every phrase behind the level
     * @param selfHarm the part of {@code matched} that suggests thoughts of suicide or self-harm. These are an
     *                 EMERGENCY too, but are answered with a crisis line and people, not with a stranger at the door.
     */
    public record Result(Level level, List<String> matched, List<String> selfHarm) {
        /** Matched phrases about physical danger or an explicit call for help. */
        public List<String> otherThanSelfHarm() { return matched.stream().filter(p -> !selfHarm.contains(p)).toList(); }
    }

    private static final List<String> SELF_HARM = List.of(
            "mar jana chaht", "mar jaana chaht", "marna chaht", "mar jau", "mar jaoon", "jeene ka mann nahi",
            "jeene ka man nahi", "jine ka man nahi", "jine ka mann nahi", "jeena nahi chaht", "jina nahi chaht", "nahi jeena",
            "nahi jina", "jeene ki ichha nahi", "jeene ki ichcha nahi", "khudkushi", "khud kushi", "aatmahatya", "atmahatya",
            "apni jaan le", "apni jaan de", "jaan de du", "jaan de doon", "khud ko khatam", "khud ko khatm", "zindagi khatam kar",
            "khud ko nuksan", "khud ko nuksaan",
            "kill myself", "killing myself", "end my life", "ending my life", "take my own life", "suicid", "want to die",
            "wanna die", "wish i was dead", "wish i were dead", "better off dead", "rather be dead", "don't want to live",
            "dont want to live", "do not want to live", "no reason to live", "want to hurt myself", "harm myself",
            "मर जाना चाह", "मरना चाह", "मर जाऊ", "जीने का मन नहीं", "जीना नहीं चाह", "नहीं जीना", "जीने की इच्छा नहीं",
            "खुदकुशी", "आत्महत्या", "अपनी जान ले", "अपनी जान दे", "जान दे दू", "खुद को खत्म", "खुद को नुकसान");

    private static final List<String> EMERGENCY = List.of(
            "gir gaya", "gir gayi", "gir gya", "gir gyi", "gir gaye", "gir gai", "gir padi", "gir pada", "phisal ga", "fisal ga",
            "i fell", "just fell", "i have fallen", "i've fallen", "ive fallen", "fallen down", "fell down", "fell in the",
            "fell on the", "fell over", "fell off", "fell from", "had a fall", "i slipped",
            "chest pain", "seene mein dard", "seene me dard", "chhati mein dard", "saans nahi",
            "saans lene mein", "saans lene me ", "saans phool", "dam ghut", "can't breathe", "cant breathe", "cannot breathe",
            "can not breathe", "not able to breathe", "unable to breathe", "trouble breathing", "difficulty breathing", "hard to breathe",
            "short of breath", "bachao", "ambulance", "behosh", "unconscious", "help me", "emergency", "khoon", "bleeding",
            "गिर गया", "गिर गई", "गिर गयी", "गिर गए", "गिर पड़", "फिसल ग", "बचाओ", "सीने में दर्द", "छाती में दर्द",
            "सांस नहीं", "साँस नहीं", "सांस लेने में", "साँस लेने में", "दम घुट", "एम्बुलेंस", "बेहोश", "खून");

    private static final List<String> CONCERN = List.of(
            "chakkar", "dizzy", "bahut dard", "severe pain", "kamzori", "weak", "bukhar", "fever", "ulti", "vomit",
            "akela", "lonely", "udaas", "dar lag", "scared", "confused", "yaad nahi aa raha",
            "चक्कर", "बहुत दर्द", "कमज़ोरी", "बुखार", "उल्टी", "अकेला", "अकेली", "उदास", "डर");

    public static Result check(String utterance) {
        if (utterance == null || utterance.isBlank()) return new Result(Level.NONE, List.of(), List.of());
        // The trailing space lets a phrase that ends in a space match the last word too.
        String t = normalize(utterance) + " ";
        List<String> selfHarm = hits(t, SELF_HARM);
        // "Fell asleep" is not a fall.
        List<String> all = new ArrayList<>(selfHarm);
        all.addAll(hits(t.replace("fell asleep", " "), EMERGENCY));
        if (!all.isEmpty()) return new Result(Level.EMERGENCY, List.copyOf(all), selfHarm);
        List<String> concerns = hits(t, CONCERN);
        return new Result(concerns.isEmpty() ? Level.NONE : Level.CONCERN, concerns, List.of());
    }

    /**
     * One spelling for text that means the same: phone keyboards type a curly apostrophe, Hindi is written with or
     * without the nukta dot (ज़/ज), and "nahi" has several Latin spellings.
     */
    static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replace("\u093C", "")
                .replaceAll("[\u2018\u2019\u02BC\u2032\u00B4`]", "'")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\b(nahin|nhi|nhin|nai|nahee)\\b", "nahi")
                .replaceAll("\\s+", " ");
    }

    private static List<String> hits(String normalized, List<String> phrases) {
        List<String> hits = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String p : phrases) {
            String key = normalize(p);
            if (normalized.contains(key) && seen.add(key)) hits.add(p.trim());
        }
        return List.copyOf(hits);
    }
}
