package dev.thesmile.dialogue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns what the player typed into an {@link Intent}.
 * <p>
 * A small hand-written scorer: every intent has phrases (worth more) and single
 * words (worth less), matched on whole words of the lower-cased message. It runs
 * entirely offline, needs no model and no network, and answers in microseconds.
 * Short messages that are only "yes"/"no" are answers to a question, never
 * topics of their own.
 */
public final class IntentClassifier {
    private record Rule(Intent intent, String[] phrases, String[] words) {
    }

    private static final List<Rule> RULES = new ArrayList<>();

    static {
        rule(Intent.WHY_HELP, new String[]{"why should i help", "why help you", "why would i help",
                "what do i get", "why should i", "why me", "what's in it for me", "whats in it for me",
                "why are you helping", "why help me", "why do you need me", "why do you need my help"},
                new String[]{"reward", "deserve"});
        rule(Intent.WHERE_GOING, new String[]{"where are we going", "where are you taking", "where to",
                "where do we go", "where now", "what now", "what next", "where are we"},
                new String[]{"destination", "next"});
        rule(Intent.WHO_BLACK, new String[]{"black smile", "the black one", "who is black", "the other one",
                "red eyes", "dark one", "the shadow"}, new String[]{"black", "shadow", "other"});
        rule(Intent.DANGEROUS, new String[]{"are you dangerous", "will you hurt", "are you going to hurt",
                "are you evil", "are you safe", "should i be afraid", "should i be scared", "will you kill"},
                new String[]{"dangerous", "evil", "hurt", "kill", "afraid", "scared", "safe"});
        rule(Intent.WHAT_HAPPENED, new String[]{"what happened", "what happened here", "what was this place",
                "what are you", "who did this", "what is this place", "why were you"},
                new String[]{"happened", "history", "before", "past"});
        rule(Intent.WHY_FOLLOW, new String[]{"why are you following", "stop following", "why follow",
                "are you following", "why are you here", "why are you always"},
                new String[]{"following", "follow", "stalking", "watching"});
        rule(Intent.WHO_ARE_YOU, new String[]{"who are you", "what is your name", "what's your name",
                "whats your name", "what are you"}, new String[]{"name", "yourself"});
        rule(Intent.WHAT_NEED, new String[]{"what do you need", "what do you want", "how can i help",
                "what should i do", "what now", "what do i do"}, new String[]{"need", "want", "task", "quest"});
        rule(Intent.TRUST, new String[]{"can i trust you", "should i trust", "do you trust me", "trust you"},
                new String[]{"trust", "believe", "honest"});
        rule(Intent.LIAR, new String[]{"you lied", "you're lying", "youre lying", "you are lying",
                "stop lying", "that's a lie", "thats a lie"}, new String[]{"liar", "lie", "lying", "lied"});
        rule(Intent.HOME, new String[]{"my house", "my home", "my base", "where i live"},
                new String[]{"home", "house", "base"});
        rule(Intent.BOOK, new String[]{"the book", "the ritual", "forgotten ritual", "torn pages", "the pages"},
                new String[]{"book", "ritual", "pages", "page", "altar"});
        rule(Intent.VILLAGE, new String[]{"the village", "the villagers", "villager blood", "villager heart"},
                new String[]{"village", "villager", "villagers", "blood", "heart", "farmer"});
        rule(Intent.BELL, new String[]{"the bell", "under the bell"}, new String[]{"bell", "chamber"});
        rule(Intent.MAP, new String[]{"the map", "the cave", "forgotten map"}, new String[]{"map", "cave", "x"});
        rule(Intent.GREETING, new String[]{"hello there", "good morning", "good evening"},
                new String[]{"hi", "hello", "hey", "greetings", "yo"});
        rule(Intent.THANKS, new String[]{"thank you", "thanks a lot"}, new String[]{"thanks", "thank", "ty"});
        rule(Intent.AGREE, new String[]{"i will", "i'll do it", "ill do it", "of course", "all right",
                "alright", "i can do that", "sure thing", "lets go", "let's go"},
                new String[]{"yes", "yeah", "yep", "ok", "okay", "sure", "fine", "agreed", "deal"});
        rule(Intent.REFUSE, new String[]{"i won't", "i wont", "no way", "not doing", "i refuse",
                "absolutely not", "i will not", "never"}, new String[]{"no", "nope", "nah", "refuse"});
        rule(Intent.INSULT, new String[]{"you are ugly", "you're ugly", "shut up", "you are creepy",
                "you're creepy"}, new String[]{"ugly", "creepy", "stupid", "idiot", "freak", "monster"});
        rule(Intent.THREAT, new String[]{"i will kill you", "i'll kill you", "i will hurt you",
                "i'm going to kill", "im going to kill", "i will destroy you"},
                new String[]{"destroy", "die"});
        rule(Intent.GO_AWAY, new String[]{"go away", "leave me alone", "get away", "leave me", "get lost"},
                new String[]{"leave", "begone"});
    }

    private IntentClassifier() {
    }

    private static void rule(Intent intent, String[] phrases, String[] words) {
        RULES.add(new Rule(intent, phrases, words));
    }

    /** Lower case, punctuation turned to spaces, single spaces, padded for whole-word matching. */
    public static String normalize(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('’', '\'');
        StringBuilder builder = new StringBuilder(lower.length() + 2).append(' ');
        boolean space = true;
        for (char c : lower.toCharArray()) {
            boolean keep = Character.isLetterOrDigit(c) || c == '\'';
            if (keep) {
                builder.append(c);
                space = false;
            } else if (!space) {
                builder.append(' ');
                space = true;
            }
        }
        if (!space) {
            builder.append(' ');
        }
        return builder.toString();
    }

    public static Intent classify(String text) {
        Map<Intent, Integer> scores = scores(text);
        Intent best = Intent.UNKNOWN;
        int bestScore = 0;
        for (Map.Entry<Intent, Integer> entry : scores.entrySet()) {
            if (entry.getValue() > bestScore) {
                best = entry.getKey();
                bestScore = entry.getValue();
            }
        }
        return best;
    }

    /** Every intent that matched at all, with its score. Used by tests. */
    public static Map<Intent, Integer> scores(String text) {
        String normal = normalize(text);
        int wordCount = normal.trim().isEmpty() ? 0 : normal.trim().split(" ").length;
        Map<Intent, Integer> scores = new LinkedHashMap<>();
        for (Rule rule : RULES) {
            int score = 0;
            for (String phrase : rule.phrases()) {
                if (normal.contains(" " + phrase + " ") || normal.contains(" " + phrase)) {
                    score += 6 + phrase.length() / 6;
                }
            }
            for (String word : rule.words()) {
                if (normal.contains(" " + word + " ")) {
                    score += 2;
                }
            }
            // "yes" and "no" are only answers when they are most of the message.
            if ((rule.intent() == Intent.AGREE || rule.intent() == Intent.REFUSE) && wordCount > 4) {
                score /= 3;
            }
            if (score > 0) {
                scores.put(rule.intent(), score);
            }
        }
        return scores;
    }
}
