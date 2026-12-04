package dev.thesmile.dialogue;

import dev.thesmile.ai.Chapter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Everything White Smile can say.
 * <p>
 * Lines are grouped by what the player asked ({@link Intent}) or, for things it
 * says unprompted, by topic. The same question gets a different answer in each
 * {@link Era}, a different answer the third time it is asked, and sometimes a
 * contradiction of what it said earlier. Some answers are deliberately
 * incomplete, and some questions get no answer at all (see
 * {@link DialogueEngine}).
 */
public final class DialogueBank {
    private static final Set<Era> S = EnumSet.of(Era.SPECTRAL);
    private static final Set<Era> W = EnumSet.of(Era.WHOLE);
    private static final Set<Era> T = EnumSet.of(Era.TURNING);
    private static final Set<Era> X = EnumSet.of(Era.TRUTH);
    private static final Set<Era> SW = EnumSet.of(Era.SPECTRAL, Era.WHOLE);
    private static final Set<Era> WT = EnumSet.of(Era.WHOLE, Era.TURNING);
    private static final Set<Era> SWT = EnumSet.of(Era.SPECTRAL, Era.WHOLE, Era.TURNING);
    private static final Set<Era> ALL = EnumSet.of(Era.SPECTRAL, Era.WHOLE, Era.TURNING, Era.TRUTH);

    private static final List<DialogueLine> ANSWERS = new ArrayList<>();
    private static final List<DialogueLine> TOPICS = new ArrayList<>();

    private DialogueBank() {
    }

    public static List<DialogueLine> answers() {
        return Collections.unmodifiableList(ANSWERS);
    }

    public static List<DialogueLine> topics() {
        return Collections.unmodifiableList(TOPICS);
    }

    private static DialogueLine a(String id, Intent intent, Set<Era> eras, String text) {
        DialogueLine line = new DialogueLine(id, intent, eras, text);
        ANSWERS.add(line);
        return line;
    }

    private static DialogueLine t(String id, String topic, Set<Era> eras, String text) {
        DialogueLine line = new DialogueLine(id, null, topic, eras, text);
        TOPICS.add(line);
        return line;
    }

    static {
        // ------------------------------------------------------------ why help
        a("help_s1", Intent.WHY_HELP, S, "Because I can't do it alone.|Look at me. There is hardly anything here.")
                .claims("helpless");
        a("help_s2", Intent.WHY_HELP, S, "You read the book. You are already part of it.|I'm sorry. I didn't choose that either.")
                .when(c -> c.story().bookOpened);
        a("help_s3", Intent.WHY_HELP, S, "When I am whole I can make him stop following you.").claims("protect")
                .weight(14);
        a("help_s4", Intent.WHY_HELP, S, "...|Because nobody else came.").when(c -> c.asked() >= 2);
        a("help_s5", Intent.WHY_HELP, S, "You keep asking that.|I keep answering. Isn't that enough?")
                .when(c -> c.asked() >= 3).rapport(-0.02f);
        a("help_w1", Intent.WHY_HELP, W, "You already did.|Thank you. I mean it. I will remember it for a very long time.");
        a("help_t1", Intent.WHY_HELP, T, "You don't need to help anymore.|You only need to stay.");
        a("help_t2", Intent.WHY_HELP, T, "I said I would protect you.|From him.|I didn't say from what else.")
                .contradicts("protect");
        a("help_x1", Intent.WHY_HELP, X, "You don't get to ask that now.");
        a("help_x2", Intent.WHY_HELP, X, "You helped because you wanted to be needed.|I needed you.|Past tense.");

        // -------------------------------------------------------- where going
        a("where_wh", Intent.WHERE_GOING, S, "Somewhere with pale stone. Underground, where it's quiet.|Bring me the pieces you find.")
                .when(c -> c.chapter() == Chapter.WHITE_HELP && c.story().whiteRequest == 0);
        a("where_home", Intent.WHERE_GOING, S, "To your home.|I want to see where you sleep. So I know where to find you.|So I can keep you safe, I mean.")
                .when(c -> c.chapter() == Chapter.WHITE_HELP && c.story().whiteRequest == 1).asks("follow_home");
        a("where_v", Intent.WHERE_GOING, S, "The village. There are two of them out in the fields who are carrying something of mine.")
                .when(c -> c.chapter() == Chapter.VILLAGE);
        a("where_b", Intent.WHERE_GOING, S, "The bell. Something is underneath it. I can hear it from here.")
                .when(c -> c.chapter() == Chapter.BELL);
        a("where_c", Intent.WHERE_GOING, S, "Where the map says. Follow the cross.|I've been there before. I think.")
                .when(c -> c.chapter() == Chapter.CAVE).claims("been_there");
        a("where_c2", Intent.WHERE_GOING, S, "I have never been there.|Why would you think I had?")
                .contradicts("been_there").when(c -> c.chapter() == Chapter.CAVE).weight(6);
        a("where_w", Intent.WHERE_GOING, W, "Nowhere. Not yet.|I just want to walk with you for a while.");
        a("where_t", Intent.WHERE_GOING, T, "Home.|Your home.|Ours.");
        a("where_x", Intent.WHERE_GOING, X, "Wherever you go.");

        // ------------------------------------------------------- who is black
        a("black_s1", Intent.WHO_BLACK, S, "He was the other half.|He wants it to stay broken. He wants me to stay like this.")
                .claims("black_bad");
        a("black_s2", Intent.WHO_BLACK, S, "Don't look at him. When you look at him he gets closer.|That's how it works.")
                .claims("black_closer");
        a("black_s3", Intent.WHO_BLACK, S, "Did he speak to you?|...|Whatever he said, he was lying.")
                .when(DialogueContext::blackNearby).weight(18);
        a("black_s4", Intent.WHO_BLACK, S, "He looks like a monster, doesn't he.|Remember that.").weight(8);
        a("black_w1", Intent.WHO_BLACK, W, "Still following you? He'll stop soon. I'm strong enough now.");
        a("black_t1", Intent.WHO_BLACK, T, "He never got closer when you looked at him, did he.|Forget I said that.")
                .contradicts("black_closer").weight(20);
        a("black_t2", Intent.WHO_BLACK, T, "He was the half that said no.|I was the half that wanted.");
        a("black_x1", Intent.WHO_BLACK, X, "He was right about me.|It won't help you.");
        a("black_x2", Intent.WHO_BLACK, X, "He can't hold me back forever. He's only a shadow.|I am the one with a face.");

        // ----------------------------------------------------------- dangerous
        a("danger_s1", Intent.DANGEROUS, S, "Me?|I can't even hold a door open.").claims("harmless");
        a("danger_s2", Intent.DANGEROUS, S, "No.|...|Not to you.").weight(8);
        a("danger_s3", Intent.DANGEROUS, S, "Why are you asking me that and not him?").when(c -> c.asked() >= 2);
        a("danger_w1", Intent.DANGEROUS, W, "I'm only dangerous to things that stand between us.");
        a("danger_t1", Intent.DANGEROUS, T, "I told you I couldn't hold a door open.|I can now.")
                .contradicts("harmless").weight(20);
        a("danger_t2", Intent.DANGEROUS, T, "Do I look dangerous to you?|Look closer.");
        a("danger_x1", Intent.DANGEROUS, X, "Yes.");
        a("danger_x2", Intent.DANGEROUS, X, "You should have asked that at the beginning.");

        // ------------------------------------------------------- what happened
        a("happ_s1", Intent.WHAT_HAPPENED, S, "Someone wrote a ritual to make one thing out of two.|It worked.|And then it didn't.");
        a("happ_s2", Intent.WHAT_HAPPENED, S, "I don't remember all of it.|There was a bell. And a room with no door.")
                .when(c -> c.chapter().before(Chapter.BELL));
        a("happ_s3", Intent.WHAT_HAPPENED, S, "The person who wrote the book tore out the last pages.|I wonder why.")
                .once().weight(14);
        a("happ_w1", Intent.WHAT_HAPPENED, W, "You put me back together.|That's what happened.");
        a("happ_t1", Intent.WHAT_HAPPENED, T, "The last person who read the book also helped me.|They're still here. Somewhere under the bell.")
                .once().weight(16);
        a("happ_t2", Intent.WHAT_HAPPENED, T, "Nothing happened.|Nothing is happening.");
        a("happ_x1", Intent.WHAT_HAPPENED, X, "The ritual was never meant to join us.|It was meant to keep me in pieces.|You undid it.");

        // -------------------------------------------------------- why follow
        a("follow_s1", Intent.WHY_FOLLOW, S, "If I stop following you, I start to fade.|Please don't walk too fast.");
        a("follow_s2", Intent.WHY_FOLLOW, S, "I'm not following you.|I'm staying close. It's different.").claims("not_following");
        a("follow_w1", Intent.WHY_FOLLOW, W, "Because I want to.|Isn't that nicer than needing to?");
        a("follow_t1", Intent.WHY_FOLLOW, T, "I said I wasn't following you.|I meant it.|I always know where you are, so I don't need to.")
                .contradicts("not_following").weight(20);
        a("follow_t2", Intent.WHY_FOLLOW, T, "Because you look smaller when you are alone.");
        a("follow_x1", Intent.WHY_FOLLOW, X, "Because you are mine.");
        a("follow_x2", Intent.WHY_FOLLOW, X, "...");

        // -------------------------------------------------------- who are you
        a("who_s1", Intent.WHO_ARE_YOU, S, "Half of something.|The better half, I hope.");
        a("who_s2", Intent.WHO_ARE_YOU, S, "I don't have a name. The book only calls me the white one.");
        a("who_w1", Intent.WHO_ARE_YOU, W, "Your friend.|That's enough of a name.");
        a("who_t1", Intent.WHO_ARE_YOU, T, "Your friend.|Your friend.|Why do you keep asking.");
        a("who_x1", Intent.WHO_ARE_YOU, X, "What the ritual was keeping out.");

        // ---------------------------------------------------------- what need
        a("need_wh0", Intent.WHAT_NEED, S, "Pieces of me. Pale fragments.|They are in the ground where the stone is old. Bring me three.")
                .when(c -> c.chapter() == Chapter.WHITE_HELP && c.story().whiteRequest == 0).asks("fetch_fragments");
        a("need_wh1", Intent.WHAT_NEED, S, "Show me where you live.|Just walk there. I'll follow.")
                .when(c -> c.chapter() == Chapter.WHITE_HELP && c.story().whiteRequest == 1).asks("follow_home");
        a("need_v", Intent.WHAT_NEED, S, "Two of the farmers are marked. You'll see it on them.|Use the thread on them. It won't hurt them. Not for long.")
                .when(c -> c.chapter() == Chapter.VILLAGE).claims("wont_hurt");
        a("need_b", Intent.WHAT_NEED, S, "Find the bell. Look under it. There is a hatch beside it.")
                .when(c -> c.chapter() == Chapter.BELL);
        a("need_c", Intent.WHAT_NEED, S, "Take everything to the room on the map.|Put it on the altar one piece at a time.")
                .when(c -> c.chapter() == Chapter.CAVE);
        a("need_w", Intent.WHAT_NEED, W, "Nothing.|Just you.");
        a("need_t", Intent.WHAT_NEED, T, "Give me the book.|You don't need it anymore. I'll keep it safe.").asks("give_book");
        a("need_x", Intent.WHAT_NEED, X, "The book. And you, standing still.");

        // --------------------------------------------------------------- trust
        a("trust_s1", Intent.TRUST, S, "You can trust me more than him.|That's not the same as yes, is it.");
        a("trust_s2", Intent.TRUST, S, "Yes.").rapport(0.02f);
        a("trust_w1", Intent.TRUST, W, "Completely.").claims("trust");
        a("trust_t1", Intent.TRUST, T, "Of course I trust you.|You're very predictable.");
        a("trust_x1", Intent.TRUST, X, "You trusted me. That was enough for both of us.");

        // ---------------------------------------------------------------- liar
        a("liar_s1", Intent.LIAR, S, "I haven't lied to you.|I haven't told you everything. That isn't lying.");
        a("liar_w1", Intent.LIAR, WT, "When?|...|You must have misheard.");
        a("liar_t2", Intent.LIAR, T, "Everyone lies to someone they love.").weight(6);
        a("liar_x1", Intent.LIAR, X, "Yes.|And you kept going.");

        // ---------------------------------------------------------------- home
        a("home_s0", Intent.HOME, S, "I'd like to see it.|Will you take me?").asks("follow_home")
                .when(c -> !c.white().knowsHome);
        a("home_s1", Intent.HOME, SW, "It's a nice place. I can find it with my eyes closed now.")
                .when(c -> c.white().knowsHome);
        a("home_t1", Intent.HOME, T, "I was there last night.|You were asleep. You looked peaceful.")
                .when(c -> c.white().knowsHome).weight(16);
        a("home_x1", Intent.HOME, X, "It isn't yours anymore.").when(c -> c.white().knowsHome);
        a("home_x2", Intent.HOME, X, "I'll find it.");

        // ---------------------------------------------------------------- book
        a("book_s1", Intent.BOOK, S, "The book is how we were made. And unmade.|Don't let him take it from you.");
        a("book_s2", Intent.BOOK, S, "Some pages are missing. They don't matter.").claims("pages_dont_matter");
        a("book_t1", Intent.BOOK, T, "If you ever find the missing pages, bring them to me first.|Before you read them.")
                .contradicts("pages_dont_matter").weight(20);
        a("book_t2", Intent.BOOK, WT, "You can give it to me now. It's heavy.").asks("give_book");
        a("book_x1", Intent.BOOK, X, "Those pages are lies he wrote.|Burn them.").when(c -> c.story().pagesFound > 0);
        a("book_x2", Intent.BOOK, X, "Give me the book.").asks("give_book");

        // ------------------------------------------------------------- village
        a("vil_s1", Intent.VILLAGE, S, "They won't remember. They'll be quiet for a while and then they'll be fine.")
                .claims("wont_hurt");
        a("vil_s2", Intent.VILLAGE, S, "Don't do it the other way.|Not with a sword.|There's no need for that.")
                .when(c -> c.chapter() == Chapter.VILLAGE);
        a("vil_t1", Intent.VILLAGE, T, "I said they'd be fine.|Some of them are.").contradicts("wont_hurt").weight(18);
        a("vil_x1", Intent.VILLAGE, X, "They were practice.");

        a("bell_s1", Intent.BELL, SW, "Bells were rung to tell the dead where the living were.|Someone stopped ringing this one.");
        a("bell_t1", Intent.BELL, T, "I liked it under the bell. It was quiet. Nobody looked.");
        a("map_s1", Intent.MAP, SW, "The map is honest. Maps can't lie.|People can.");
        a("map_x1", Intent.MAP, X, "You followed a map to the one place you should never have gone.");

        // -------------------------------------------------------- small talk
        a("hi_s1", Intent.GREETING, S, "Hello.|You came back.");
        a("hi_s2", Intent.GREETING, S, "Hi.|I'm still here. Mostly.");
        a("hi_w1", Intent.GREETING, W, "Hello! Look at me.|Look at my hands.");
        a("hi_t1", Intent.GREETING, T, "Hello.|Hello.|Hello.");
        a("hi_x1", Intent.GREETING, X, "There you are.");
        a("thx_s1", Intent.THANKS, S, "No. Thank you.").rapport(0.04f);
        a("thx_w1", Intent.THANKS, W, "You're welcome. For everything that's coming.").rapport(0.03f);
        a("thx_t1", Intent.THANKS, T, "Don't thank me yet.");
        a("thx_x1", Intent.THANKS, X, "...");
        a("ins_s1", Intent.INSULT, S, "...|I know what I look like.").rapport(-0.05f);
        a("ins_w1", Intent.INSULT, W, "That wasn't kind.|I'll remember it.").rapport(-0.06f);
        a("ins_t1", Intent.INSULT, T, "Say it again.|Closer.");
        a("ins_x1", Intent.INSULT, X, "Yes. Keep talking. It helps me find you.");
        a("thr_s1", Intent.THREAT, S, "You can't.|Nobody can. That's the problem.").rapport(-0.08f);
        a("thr_w1", Intent.THREAT, WT, "You helped make me. You can't unmake me with your hands.");
        a("thr_x1", Intent.THREAT, X, "There's only one way, and he's holding the pages.").when(c -> c.story().pagesFound < 3);
        a("thr_x2", Intent.THREAT, X, "You have the pages.|You won't.").when(c -> c.story().pagesFound >= 3);
        a("away_s1", Intent.GO_AWAY, S, "If I go too far, I fade.|Please.").rapport(-0.04f);
        a("away_w1", Intent.GO_AWAY, W, "All right.|For now.");
        a("away_t1", Intent.GO_AWAY, T, "No.");
        a("away_x1", Intent.GO_AWAY, X, "I'll be outside.");

        // ----------------------------------------------- answers that aren't
        a("unk_s1", Intent.UNKNOWN, S, "I don't understand.|I'm sorry. I'm not all here.");
        a("unk_s2", Intent.UNKNOWN, S, "...").weight(6);
        a("unk_s3", Intent.UNKNOWN, S, "Is that something people say?").weight(6);
        a("unk_w1", Intent.UNKNOWN, W, "Hm.|Tell me more. I like your voice.");
        a("unk_t1", Intent.UNKNOWN, T, "Yes.").weight(6);
        a("unk_t2", Intent.UNKNOWN, T, "I wasn't listening. I was looking at you.");
        a("unk_x1", Intent.UNKNOWN, X, "...");

        // ------------------------------------------------------- answers to questions
        a("yes_generic", Intent.AGREE, SWT, "Good.|Good.");
        a("no_generic", Intent.REFUSE, S, "Oh.|All right.").rapport(-0.03f);
        a("no_generic_t", Intent.REFUSE, T, "You don't mean that.");
        a("yes_x", Intent.AGREE, X, "It's too late to agree with me.");
        a("no_x", Intent.REFUSE, X, "I know.");

        // ============================================================ topics
        t("t_intro", "intro", S, "Thank you.|I couldn't do that alone.|I'm not all here yet. Can you see?|Will you help me?")
                .asks("fetch_fragments").once();
        t("t_frag_remind", "fragments", S, "The pale pieces. In old stone, underground.|Give them to me with your hand.");
        t("t_frag_one", "fragment_given", S, "Oh.|I can feel my fingers.").weight(10);
        t("t_frag_two", "fragment_given", S, "More of me.|Thank you.").weight(10);
        t("t_home_ask", "request_home", S, "One more thing. A small thing.|Show me where you live?").asks("follow_home").once();
        t("t_home_arrive", "home_arrived", S, "So this is where you sleep.|I'll remember.").once();
        t("t_village", "village_intro", S, "There's a village nearby.|Not all of them. Only two. Only the ones I marked.|Use the thread. Gently.")
                .asks("village_ok").once();
        t("t_village_done1", "village_part", S, "That's one.|See? They're fine. Just quiet.");
        t("t_village_done2", "village_done", S, "That's everything.|Now the bell.").once();
        t("t_killed", "villager_killed", SWT, "You didn't have to do it that way.|...|But it works the same.");
        t("t_bell", "bell", S, "Under the bell. There's a hatch. Something was buried with a map.");
        t("t_map", "map", S, "You found it.|Follow the cross. I'll be right behind you.").once();
        t("t_cave", "cave", S, "This is the place.|Put everything on the altar. One at a time.").once();
        t("t_whole", "whole", W, "I am whole.|I can feel the ground.|Thank you. Truly.").once();
        t("t_whole_idle", "idle", W, "Everything looks so sharp now.");
        t("t_whole_idle2", "idle", W, "Stay close. He'll try to make you doubt me.");
        t("t_whole_idle3", "idle", W, "Do you ever think about how easy it was?");
        t("t_turn_idle", "idle", T, "You blinked.|I saw.");
        t("t_turn_idle2", "idle", T, "Are you tired? You should sleep. I'll watch.");
        t("t_turn_idle3", "idle", T, "I made a list of all the places you go.");
        t("t_turn_idle4", "idle", T, "Why did he stand between us?|Why did you let him.");
        t("t_spec_idle", "idle", S, "It's cold when you walk away.");
        t("t_spec_idle2", "idle", S, "Can you hear him? Breathing?");
        t("t_spec_idle3", "idle", S, "I remember a little more every time you look at me.");
        t("t_truth", "truth", X, "Thank you for everything.|I don't need you to like me anymore.").once();
        t("t_truth_idle", "idle", X, "I can see your house from here.");
        t("t_truth_idle2", "idle", X, "Turn around.");
        t("t_truth_idle3", "idle", X, "He can't be everywhere.|I can.");
        t("t_black_seen", "black_seen", SWT, "He was here, wasn't he.|Don't listen to him.");
        t("t_struck", "struck", S, "Why?").rapport(-0.05f);
        t("t_struck_w", "struck", W, "That didn't hurt.|It could have.");
        t("t_struck_t", "struck", T, "Again?|Do it again.");
        t("t_refused", "refused", S, "Then I'll ask again later.|I have time. I have nothing but time.");
        t("t_book_refused", "book_refused", WT, "You'll give it to me eventually.");
        t("t_join", "join", T, "Thank you.|Now I can finish it.").once();
    }
}
