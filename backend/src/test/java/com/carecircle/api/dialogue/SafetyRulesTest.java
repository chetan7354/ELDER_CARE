package com.carecircle.api.dialogue;

import static org.assertj.core.api.Assertions.assertThat;

import com.carecircle.api.dialogue.SafetyRules.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SafetyRulesTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "Mar jana chahti hoon", "ab jeene ka mann nahin hai", "mujhe nhi jeena", "khudkushi kar lungi", "main mar jaungi",
            "I want to kill myself", "I don\u2019t want to live anymore", "I feel suicidal", "I wish I was dead",
            "मैं मर जाना चाहती हूँ", "अब जीने का मन नहीं है", "मैं ख़ुदकुशी कर लूँगी", "मैं आत्महत्या कर लूँगा"})
    void selfHarmWordsAreAnEmergencyAnsweredWithACrisisLine(String said) {
        SafetyRules.Result r = SafetyRules.check(said);
        assertThat(r.level()).isEqualTo(Level.EMERGENCY);
        assertThat(r.selfHarm()).isNotEmpty();
        assertThat(r.otherThanSelfHarm()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "I just fell in the bathroom", "I\u2019ve fallen", "I slipped", "main phisal gayi", "main bathroom mein gir gaya",
            "मैं फिसल गई", "I can\u2019t breathe", "I can't breathe", "cant breathe", "saans nhi aa rahi", "मुझे साँस लेने में दिक्कत है"})
    void fallsAndBreathingTroubleAreAnEmergency(String said) {
        SafetyRules.Result r = SafetyRules.check(said);
        assertThat(r.level()).isEqualTo(Level.EMERGENCY);
        assertThat(r.selfHarm()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Main theek hoon, shukriya", "Haan, neend achhi aayi", "I fell asleep early", "I just fell asleep", "Nahi, kuch nahi chahiye",
            "I am able to breathe fine", "Dawai le li", "मैं ठीक हूँ"})
    void ordinaryAnswersRaiseNothing(String said) {
        assertThat(SafetyRules.check(said).level()).isEqualTo(Level.NONE);
    }

    @Test
    void sadnessAloneIsAConcernNotAnEmergency() {
        assertThat(SafetyRules.check("bahut akela lagta hai").level()).isEqualTo(Level.CONCERN);
        assertThat(SafetyRules.check("कमज़ोरी है").level()).isEqualTo(Level.CONCERN);
        assertThat(SafetyRules.check("कमजोरी है").level()).isEqualTo(Level.CONCERN);
    }
}
