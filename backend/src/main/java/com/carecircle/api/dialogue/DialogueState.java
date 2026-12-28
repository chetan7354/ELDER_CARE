package com.carecircle.api.dialogue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Serializable conversation state kept in call_sessions.state between turns. */
public class DialogueState {
    /** After words about suicide or self-harm: stop the usual questions and close with support. */
    public static final String SUPPORT = "SUPPORT";

    public String step = "START";
    public String slot;
    public String language;
    public String name;
    public int silentTurns;
    public String wellbeing = "UNKNOWN";
    public String medicines = "UNABLE_TO_CONFIRM";
    public boolean helpRequested;
    public boolean humanRequested;
    public boolean optOutRequested;
    public boolean engaged;
    public List<String> concerns = new ArrayList<>();
    public List<String> unanswered = new ArrayList<>();
    public List<Line> transcript = new ArrayList<>();
    /** Medicines due in this slot, asked about one by one. Empty → one general medicine question. */
    public List<Med> meds = new ArrayList<>();
    public int medIndex;
    /** Medicine id → TAKEN_CONFIRMED / NOT_TAKEN / UNSURE / SKIPPED_PER_DOCTOR / UNABLE_TO_CONFIRM. */
    public Map<String, String> medResults = new LinkedHashMap<>();

    public static class Med {
        public String id;
        public String name;
        public Med() {}
        public Med(String id, String name) { this.id = id; this.name = name; }
    }

    public record Line(String speaker, String text) {}
}
