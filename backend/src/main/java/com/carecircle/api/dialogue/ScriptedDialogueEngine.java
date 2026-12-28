package com.carecircle.api.dialogue;

import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * FREE, deterministic, rule-based conversation (no AI model, no cost). Asks the slot's questions in
 * Hinglish, Hindi or English and extracts answers with keyword rules. Anything it can't understand
 * is recorded as UNKNOWN / UNABLE_TO_CONFIRM — never as a positive answer.
 */
@Component
public class ScriptedDialogueEngine implements DialogueEngine {
    public static final String NAME = "scripted-v1";

    @Override
    public String name() { return NAME; }

    @Override
    public Turn start(DialogueState s) {
        s.step = "FEELING";
        String greet = switch (s.slot) {
            case "MORNING" -> say(s, "Namaste %s, good morning! Main CareCircle se bol rahi hoon. Aap kaise hain aaj?",
                    "नमस्ते %s, सुप्रभात! मैं केयरसर्कल से बोल रही हूँ। आज आप कैसे हैं?",
                    "Namaste %s, good morning! This is CareCircle calling. How are you feeling today?");
            case "AFTERNOON" -> say(s, "Namaste %s! CareCircle se bol rahi hoon. Dopahar kaisi chal rahi hai, aap kaise hain?",
                    "नमस्ते %s! केयरसर्कल से बोल रही हूँ। दोपहर कैसी चल रही है, आप कैसे हैं?",
                    "Hello %s! CareCircle here. How is your afternoon going, how are you feeling?");
            default -> say(s, "Namaste %s, shubh sandhya! CareCircle se bol rahi hoon. Aaj ka din kaisa raha?",
                    "नमस्ते %s, शुभ संध्या! केयरसर्कल से बोल रही हूँ। आज का दिन कैसा रहा?",
                    "Good evening %s! CareCircle here. How was your day?");
        };
        return ai(s, greet, false);
    }

    @Override
    public Turn reply(DialogueState s, String text) {
        String t = text == null ? "" : text.trim().toLowerCase(Locale.ROOT).replace('\u2019', '\'');
        s.transcript.add(new DialogueState.Line("SENIOR", text == null ? "" : text.trim()));

        if (t.isEmpty()) {
            s.silentTurns++;
            if (s.silentTurns >= 2) {
                s.unanswered.add(s.step);
                return ai(s, say(s, "Lagta hai awaaz nahi aa rahi. Main thodi der mein phir call karungi. Dhyan rakhiye.",
                        "लगता है आवाज़ नहीं आ रही। मैं थोड़ी देर में फिर कॉल करूँगी। ध्यान रखिए।",
                        "I can't seem to hear you. I'll call again a little later. Take care."), true);
            }
            return ai(s, say(s, "Kya aap mujhe sun pa rahe hain, %s?", "क्या आप मुझे सुन पा रहे हैं, %s?", "Can you hear me, %s?"), false);
        }
        s.silentTurns = 0;
        s.engaged = true;

        if (any(t, "call mat", "phone mat", "mat karna call", "mat karo call", "stop calling", "don't call", "dont call",
                "कॉल मत", "फ़ोन मत", "फोन मत")) {
            s.optOutRequested = true;
            s.concerns.add("SENIOR_ASKED_TO_STOP_CALLS");
            s.step = "END";
            return ai(s, say(s, "Theek hai %s, main aapki baat apni team ko bata dungi aur hum aapki marzi ka poora dhyan rakhenge. Kabhi bhi madad chahiye ho to humein call kar sakte hain. Namaste.",
                    "ठीक है %s, मैं आपकी बात अपनी टीम को बता दूँगी और हम आपकी मर्ज़ी का पूरा ध्यान रखेंगे। कभी भी मदद चाहिए हो तो हमें कॉल कर सकते हैं। नमस्ते।",
                    "Of course, %s. I'll let my team know and we will respect your wish. You can always call us if you need help. Goodbye."), true);
        }
        if (any(t, "insaan se", "kisi se baat", "human", "real person", "kisi aadmi", "इंसान से", "किसी से बात")) {
            s.humanRequested = true;
            s.helpRequested = true;
            s.concerns.add("HUMAN_REQUESTED");
        }

        switch (s.step) {
            case DialogueState.SUPPORT -> {
                // They spoke of ending their life a moment ago: no sleep or medicine questions after that.
                s.step = "END";
                return ai(s, say(s, "Mujhe batane ke liye shukriya, %s. Aap akele nahi hain. Hamari team aapse baat karegi. Tab tak kisi apne ke paas rahiye, ya 14416 par kabhi bhi baat kar sakte hain. Turant khatra ho to 112 par call kariye.",
                        "मुझे बताने के लिए शुक्रिया, %s। आप अकेले नहीं हैं। हमारी टीम आपसे बात करेगी। तब तक किसी अपने के पास रहिए, या 14416 पर कभी भी बात कर सकते हैं। तुरंत खतरा हो तो 112 पर कॉल करिए।",
                        "Thank you for telling me, %s. You are not alone. Our team will talk to you. Until then, please stay with someone you trust, or call 14416 at any time. If you are in danger right now, call 112."), true);
            }
            case "FEELING" -> {
                s.wellbeing = negative(t) ? "POOR" : positive(t) ? "GOOD" : "UNKNOWN";
                if ("UNKNOWN".equals(s.wellbeing)) s.unanswered.add("FEELING");
                if ("POOR".equals(s.wellbeing)) s.concerns.add("NOT_FEELING_WELL");
                s.step = switch (s.slot) { case "MORNING" -> "SLEEP"; case "AFTERNOON" -> "MEAL"; default -> "DAY"; };
                String pre = "POOR".equals(s.wellbeing)
                        ? say(s, "Yeh sunkar chinta hui. Agar zyada takleef ho to doctor se zaroor baat kariye. ", "यह सुनकर चिंता हुई। अगर ज़्यादा तकलीफ़ हो तो डॉक्टर से ज़रूर बात करिए। ", "I'm sorry to hear that. If it gets worse, please do speak to a doctor. ")
                        : say(s, "Accha. ", "अच्छा। ", "Alright. ");
                String q = switch (s.step) {
                    case "SLEEP" -> say(s, "Raat ko neend theek aayi?", "रात को नींद ठीक आई?", "Did you sleep well last night?");
                    case "MEAL" -> say(s, "Dopahar ka khana kha liya?", "दोपहर का खाना खा लिया?", "Have you had lunch?");
                    default -> say(s, "Aaj koi takleef to nahi hui?", "आज कोई तकलीफ़ तो नहीं हुई?", "Did you have any health trouble today?");
                };
                return ai(s, pre + q, false);
            }
            case "SLEEP", "MEAL", "DAY" -> {
                boolean bad = "DAY".equals(s.step) ? yes(t) && !no(t) : no(t) || negative(t);
                if (bad) s.concerns.add(switch (s.step) { case "SLEEP" -> "POOR_SLEEP"; case "MEAL" -> "MISSED_MEAL"; default -> "HEALTH_TROUBLE_TODAY"; });
                if (!yes(t) && !no(t) && !positive(t) && !negative(t)) s.unanswered.add(s.step);
                s.step = "MEDICINE";
                if (!s.meds.isEmpty()) {
                    return ai(s, String.format(say(s, "Aur %s, kya aapne apni %s le li?", "और %s, क्या आपने अपनी %s ले ली?", "And %s, have you taken your %s?"),
                            s.name, s.meds.get(0).name), false);
                }
                String when = switch (s.slot) { case "MORNING" -> say(s, "subah", "सुबह", "morning"); case "AFTERNOON" -> say(s, "dopahar", "दोपहर", "afternoon"); default -> say(s, "shaam", "शाम", "evening"); };
                return ai(s, String.format(say(s, "Aur %%s, kya aapne apni %s ki dawai le li?", "और %%s, क्या आपने अपनी %s की दवाई ले ली?", "And %%s, have you taken your %s medicine?"), when)
                        .formatted(s.name), false);
            }
            case "MEDICINE" -> {
                String status = medicineAnswer(t);
                if (!s.meds.isEmpty()) {
                    DialogueState.Med m = s.meds.get(s.medIndex);
                    s.medResults.put(m.id, status);
                    if ("UNABLE_TO_CONFIRM".equals(status)) s.unanswered.add("MEDICINE: " + m.name);
                    s.medIndex++;
                    if (s.medIndex < s.meds.size()) {
                        String pre = "NOT_TAKEN".equals(status) ? doctorAdvice(s) : "";
                        return ai(s, pre + String.format(say(s, "Aur kya %s bhi le li?", "और क्या %s भी ले ली?", "And have you taken your %s too?"),
                                s.meds.get(s.medIndex).name), false);
                    }
                    s.medicines = overall(s.medResults.values());
                } else {
                    s.medicines = status;
                    if ("UNABLE_TO_CONFIRM".equals(status)) s.unanswered.add("MEDICINE");
                }
                s.step = "HELP";
                boolean anyNotTaken = "NOT_TAKEN".equals(s.medicines) || s.medResults.containsValue("NOT_TAKEN");
                String pre = anyNotTaken ? doctorAdvice(s) : "";
                return ai(s, pre + say(s, "Kya aapko aaj kisi cheez ki zaroorat hai, ya kisi se baat karni hai?", "क्या आपको आज किसी चीज़ की ज़रूरत है, या किसी से बात करनी है?", "Do you need anything today, or would you like to talk to someone from our team?"), false);
            }
            case "HELP" -> {
                if (yes(t) && !no(t) || any(t, "chahiye", "zaroorat", "need", "चाहिए", "ज़रूरत")) {
                    if (!no(t)) {
                        s.helpRequested = true;
                        s.concerns.add("HELP_REQUESTED: " + (text.length() > 200 ? text.substring(0, 200) : text.trim()));
                    }
                }
                s.step = "END";
                String close = s.helpRequested
                        ? say(s, "Theek hai, main hamari team ko bata rahi hoon, woh aapse jaldi sampark karenge. Apna dhyan rakhiye, %s. Namaste!", "ठीक है, मैं हमारी टीम को बता रही हूँ, वह आपसे जल्दी संपर्क करेंगे। अपना ध्यान रखिए, %s। नमस्ते!", "Alright, I'm letting our team know and they will contact you soon. Take care, %s. Goodbye!")
                        : say(s, "Accha laga aapse baat karke, %s. Apna dhyan rakhiye. Namaste!", "अच्छा लगा आपसे बात करके, %s। अपना ध्यान रखिए। नमस्ते!", "It was lovely talking to you, %s. Take care. Goodbye!");
                return ai(s, close, true);
            }
            default -> {
                s.step = "END";
                return ai(s, say(s, "Dhanyavaad %s. Namaste!", "धन्यवाद %s। नमस्ते!", "Thank you %s. Goodbye!"), true);
            }
        }
    }

    // ---- helpers ----

    /**
     * Classifies one medicine answer. Anything not clearly understood is UNABLE_TO_CONFIRM, never "taken".
     * "Doctor stopped it" is recorded as the senior's report; the AI never advises on stopping or changing medicine.
     */
    public static String medicineAnswer(String t) {
        if (any(t, "pata nahi", "yaad nahi", "not sure", "don't know", "dont know", "पता नहीं", "याद नहीं")) return "UNSURE";
        if (any(t, "doctor ne mana", "doctor ne band", "doctor said", "doctor told", "doctor ne kaha", "डॉक्टर ने मना", "डॉक्टर ने बंद")) return "SKIPPED_PER_DOCTOR";
        if (no(t) || any(t, "bhool", "forgot", "भूल")) return "NOT_TAKEN";
        if (yes(t) || any(t, "le li", "le liya", "kha li", "kha liya", "took", "taken", "ले ली", "ले लिया", "खा ली")) return "TAKEN_CONFIRMED";
        return "UNABLE_TO_CONFIRM";
    }

    /** Worst answer wins: one missed medicine is enough to need follow-up. */
    public static String overall(java.util.Collection<String> results) {
        for (String w : List.of("NOT_TAKEN", "UNABLE_TO_CONFIRM", "UNSURE", "SKIPPED_PER_DOCTOR")) {
            if (results.contains(w)) return w;
        }
        return results.isEmpty() ? "UNABLE_TO_CONFIRM" : "TAKEN_CONFIRMED";
    }

    private static String doctorAdvice(DialogueState s) {
        return say(s, "Koi baat nahi. Doctor ne jaise bataya hai waise hi lijiye; kuch samajh na aaye to doctor ya parivaar se poochh lijiye. ",
                "कोई बात नहीं। डॉक्टर ने जैसे बताया है वैसे ही लीजिए; कुछ समझ न आए तो डॉक्टर या परिवार से पूछ लीजिए। ",
                "That's okay. Please take it the way your doctor advised, and check with your doctor or family if unsure. ");
    }

    private Turn ai(DialogueState s, String text, boolean ended) {
        String line = text.contains("%s") ? text.formatted(s.name) : text;
        s.transcript.add(new DialogueState.Line("AI", line));
        return new Turn(line, ended);
    }

    private static String say(DialogueState s, String hinglish, String hindi, String english) {
        return switch (s.language) { case "hi" -> hindi; case "en" -> english; default -> hinglish; };
    }

    private static boolean any(String t, String... words) {
        for (String w : words) if (t.contains(w)) return true;
        return false;
    }

    private static final List<String> YES = List.of("haan", "han", "haa", "ha ", "ji haan", "yes", "yeah", "hmm", "le li", "kha liya", "हाँ", "हां", "जी");
    private static final List<String> NO = List.of("nahi", "nahin", "nhi", "no ", "not ", "nope", "नहीं", "नही");

    private static boolean yes(String t) { String x = t + " "; return YES.stream().anyMatch(x::contains) || x.startsWith("ha "); }
    private static boolean no(String t) { String x = t + " "; return NO.stream().anyMatch(x::contains) || x.equals("no "); }

    private static boolean positive(String t) {
        return any(t, "theek", "thik", "accha", "achha", "acha", "badhiya", "badiya", "mast", "fine", "good", "well", "great",
                "ठीक", "अच्छा", "बढ़िया") && !negative(t);
    }

    private static boolean negative(String t) {
        return any(t, "theek nahi", "thik nahi", "accha nahi", "achha nahi", "kharab", "bimar", "beemar", "not well", "not good",
                "unwell", "bad", "dard", "pain", "takleef", "ठीक नहीं", "खराब", "बीमार", "दर्द", "तकलीफ़", "तकलीफ");
    }
}
