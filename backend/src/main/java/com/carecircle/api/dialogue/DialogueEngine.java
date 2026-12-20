package com.carecircle.api.dialogue;

/**
 * Conversation brain for a check-in call. Implementations must never diagnose, never advise on
 * medicines or doses, and must always offer a human. Safety rules run outside the engine.
 */
public interface DialogueEngine {
    String name();

    /** Opening line. */
    Turn start(DialogueState state);

    /** Next line after the senior says something (empty string = silence). */
    Turn reply(DialogueState state, String seniorText);

    record Turn(String text, boolean ended) {}
}
