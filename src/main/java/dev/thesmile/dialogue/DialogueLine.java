package dev.thesmile.dialogue;

import java.util.EnumSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * One thing White Smile can say. A line is a few short messages ("|" splits
 * them; they arrive with pauses between), the conditions under which it may be
 * said, and what saying it changes: a claim it can later contradict, or a
 * question it is now waiting for an answer to.
 */
public final class DialogueLine {
    final String id;
    final Intent intent;
    /** For lines it says unprompted: what they are about. Null for answers. */
    final String topic;
    final Set<Era> eras;
    final String[] parts;
    int weight = 10;
    boolean once;
    Predicate<DialogueContext> condition = context -> true;
    String claims;
    String contradicts;
    String asks;
    float rapport;

    DialogueLine(String id, Intent intent, Set<Era> eras, String text) {
        this(id, intent, null, eras, text);
    }

    DialogueLine(String id, Intent intent, String topic, Set<Era> eras, String text) {
        this.id = id;
        this.intent = intent;
        this.topic = topic;
        this.eras = eras.isEmpty() ? EnumSet.noneOf(Era.class) : EnumSet.copyOf(eras);
        this.parts = text.split("\\|");
    }

    public String id() {
        return this.id;
    }

    public Intent intent() {
        return this.intent;
    }

    public String topic() {
        return this.topic;
    }

    public String[] parts() {
        return this.parts;
    }

    public String asks() {
        return this.asks;
    }

    public String claims() {
        return this.claims;
    }

    public String contradicts() {
        return this.contradicts;
    }

    public float rapport() {
        return this.rapport;
    }

    public boolean isOnce() {
        return this.once;
    }

    DialogueLine weight(int weight) {
        this.weight = weight;
        return this;
    }

    DialogueLine once() {
        this.once = true;
        return this;
    }

    DialogueLine when(Predicate<DialogueContext> condition) {
        this.condition = this.condition.and(condition);
        return this;
    }

    /** It said something it can be caught out on later. */
    DialogueLine claims(String key) {
        this.claims = key;
        return this;
    }

    /** Only once it has claimed this: the line that quietly says the opposite. */
    DialogueLine contradicts(String key) {
        this.contradicts = key;
        return this.when(context -> context.claimed(key));
    }

    /** Ends with a question; the next yes or no is an answer to it. */
    DialogueLine asks(String question) {
        this.asks = question;
        return this;
    }

    DialogueLine rapport(float delta) {
        this.rapport = delta;
        return this;
    }

    boolean fits(DialogueContext context) {
        return this.eras.contains(context.era()) && this.condition.test(context)
                && !(this.once && context.white().spoken.contains(this.id));
    }
}
