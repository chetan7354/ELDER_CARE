package com.carecircle.api.dialogue;

import java.util.ArrayList;
import java.util.List;

/** Serializable conversation state kept in call_sessions.state between turns. */
public class DialogueState {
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

    public record Line(String speaker, String text) {}
}
