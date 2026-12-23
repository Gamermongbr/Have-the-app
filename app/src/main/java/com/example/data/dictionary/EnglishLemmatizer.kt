package com.example.data.dictionary

import java.util.Locale

object EnglishLemmatizer {

    private val irregulars: Map<String, String> = mapOf(
        "am" to "be",
        "is" to "be",
        "are" to "be",
        "was" to "be",
        "were" to "be",
        "been" to "be",
        "being" to "be",
        "had" to "have",
        "has" to "have",
        "having" to "have",
        "did" to "do",
        "does" to "do",
        "done" to "do",
        "doing" to "do",
        "went" to "go",
        "gone" to "go",
        "goes" to "go",
        "came" to "come",
        "became" to "become",
        "began" to "begin",
        "begun" to "begin",
        "bent" to "bend",
        "bet" to "bet",
        "bit" to "bite",
        "bitten" to "bite",
        "blew" to "blow",
        "blown" to "blow",
        "broke" to "break",
        "broken" to "break",
        "brought" to "bring",
        "built" to "build",
        "burnt" to "burn",
        "bought" to "buy",
        "caught" to "catch",
        "chose" to "choose",
        "chosen" to "choose",
        "clung" to "cling",
        "crept" to "creep",
        "dealt" to "deal",
        "dug" to "dig",
        "drew" to "draw",
        "drawn" to "draw",
        "dreamt" to "dream",
        "drank" to "drink",
        "drunk" to "drink",
        "drove" to "drive",
        "driven" to "drive",
        "ate" to "eat",
        "eaten" to "eat",
        "fell" to "fall",
        "fallen" to "fall",
        "fed" to "feed",
        "felt" to "feel",
        "fought" to "fight",
        "found" to "find",
        "fled" to "flee",
        "flew" to "fly",
        "flown" to "fly",
        "forbade" to "forbid",
        "forbidden" to "forbid",
        "forgot" to "forget",
        "forgotten" to "forget",
        "forgave" to "forgive",
        "forgiven" to "forgive",
        "froze" to "freeze",
        "frozen" to "freeze",
        "got" to "get",
        "gotten" to "get",
        "gave" to "give",
        "given" to "give",
        "grew" to "grow",
        "grown" to "grow",
        "hung" to "hang",
        "heard" to "hear",
        "hid" to "hide",
        "hidden" to "hide",
        "held" to "hold",
        "kept" to "keep",
        "knelt" to "kneel",
        "knew" to "know",
        "known" to "know",
        "laid" to "lay",
        "led" to "lead",
        "leant" to "lean",
        "leapt" to "leap",
        "learnt" to "learn",
        "left" to "leave",
        "lent" to "lend",
        "lit" to "light",
        "lost" to "lose",
        "made" to "make",
        "meant" to "mean",
        "met" to "meet",
        "paid" to "pay",
        "rode" to "ride",
        "ridden" to "ride",
        "rang" to "ring",
        "rung" to "ring",
        "rose" to "rise",
        "risen" to "rise",
        "ran" to "run",
        "said" to "say",
        "saw" to "see",
        "seen" to "see",
        "sought" to "seek",
        "sold" to "sell",
        "sent" to "send",
        "shook" to "shake",
        "shaken" to "shake",
        "shone" to "shine",
        "shot" to "shoot",
        "shown" to "show",
        "shrank" to "shrink",
        "shrunk" to "shrink",
        "sang" to "sing",
        "sung" to "sing",
        "sank" to "sink",
        "sunk" to "sink",
        "sat" to "sit",
        "slept" to "sleep",
        "slid" to "slide",
        "spoke" to "speak",
        "spoken" to "speak",
        "spent" to "spend",
        "spun" to "spin",
        "spat" to "spit",
        "sprang" to "spring",
        "sprung" to "spring",
        "stood" to "stand",
        "stole" to "steal",
        "stolen" to "steal",
        "stuck" to "stick",
        "stung" to "sting",
        "struck" to "strike",
        "swore" to "swear",
        "sworn" to "swear",
        "swept" to "sweep",
        "swam" to "swim",
        "swum" to "swim",
        "swung" to "swing",
        "took" to "take",
        "taken" to "take",
        "taught" to "teach",
        "tore" to "tear",
        "torn" to "tear",
        "told" to "tell",
        "thought" to "think",
        "threw" to "throw",
        "thrown" to "throw",
        "understood" to "understand",
        "woke" to "wake",
        "woken" to "wake",
        "wore" to "wear",
        "worn" to "wear",
        "wept" to "weep",
        "won" to "win",
        "wound" to "wind",
        "wrote" to "write",
        "written" to "write",
        "better" to "good",
        "best" to "good",
        "worse" to "bad",
        "worst" to "bad",
        "further" to "far",
        "furthest" to "far",
        "children" to "child",
        "men" to "man",
        "women" to "woman",
        "people" to "person",
        "mice" to "mouse",
        "geese" to "goose",
        "teeth" to "tooth",
        "feet" to "foot",
        "oxen" to "ox",
        "knives" to "knife",
        "wives" to "wife",
        "lives" to "life",
        "leaves" to "leaf",
        "shelves" to "shelf",
        "halves" to "half",
        "wolves" to "wolf",
        "thieves" to "thief",
        "criteria" to "criterion",
        "phenomena" to "phenomenon",
        "analyses" to "analysis",
        "crises" to "crisis",
        "theses" to "thesis",
        "hypotheses" to "hypothesis"
    )

    fun cleanToken(raw: String): String {
        val normalized = raw
            .replace("\uFB01", "fi")
            .replace("\uFB02", "fl")
            .replace("\uFB00", "ff")
            .replace("\uFB03", "ffi")
            .replace("\uFB04", "ffl")
            .replace('’', '\'')
            .replace('‘', '\'')
            .trim()

        // Strip leading and trailing punctuation/quotes/digits
        var start = 0
        var end = normalized.length
        while (start < end && !normalized[start].isLetter()) start++
        while (end > start && !normalized[end - 1].isLetter()) end--
        var token = normalized.substring(start, end).lowercase(Locale.ROOT)
        if (token.endsWith("'s")) {
            token = token.removeSuffix("'s")
        }
        return token
    }

    fun candidateLemmas(cleanWord: String): List<String> {
        val out = linkedSetOf<String>()
        if (cleanWord.isBlank()) return emptyList()

        irregulars[cleanWord]?.let { out.add(it) }

        if (cleanWord.contains('-')) {
            out.add(cleanWord.replace("-", ""))
            cleanWord.split('-').filter { it.length >= 2 }.forEach { out.add(it) }
        }

        // Plurals & 3rd-person singular verbs
        if (cleanWord.endsWith("ies") && cleanWord.length > 4) {
            out.add(cleanWord.dropLast(3) + "y")
        }
        if (cleanWord.endsWith("ves") && cleanWord.length > 4) {
            out.add(cleanWord.dropLast(3) + "f")
            out.add(cleanWord.dropLast(3) + "fe")
        }
        if (cleanWord.endsWith("es") && cleanWord.length > 3) {
            out.add(cleanWord.dropLast(2))
            out.add(cleanWord.dropLast(1))
        }
        if (cleanWord.endsWith("s") && !cleanWord.endsWith("ss") && cleanWord.length > 2) {
            out.add(cleanWord.dropLast(1))
        }

        // Past & participle (-ied, -ed)
        if (cleanWord.endsWith("ied") && cleanWord.length > 4) {
            out.add(cleanWord.dropLast(3) + "y")
        }
        if (cleanWord.endsWith("ed") && cleanWord.length > 3) {
            val stem = cleanWord.dropLast(2)
            out.add(stem)
            out.add(stem + "e")
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
        }

        // Progressive (-ing)
        if (cleanWord.endsWith("ing") && cleanWord.length > 4) {
            val stem = cleanWord.dropLast(3)
            out.add(stem)
            out.add(stem + "e")
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
            if (stem.endsWith("y")) {
                out.add(stem.dropLast(1) + "ie")
            }
        }

        // Comparatives & superlatives (-er, -est)
        if (cleanWord.endsWith("ier") && cleanWord.length > 4) {
            out.add(cleanWord.dropLast(3) + "y")
        }
        if (cleanWord.endsWith("er") && cleanWord.length > 3) {
            val stem = cleanWord.dropLast(2)
            out.add(stem)
            out.add(stem + "e")
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
        }
        if (cleanWord.endsWith("iest") && cleanWord.length > 5) {
            out.add(cleanWord.dropLast(4) + "y")
        }
        if (cleanWord.endsWith("est") && cleanWord.length > 4) {
            val stem = cleanWord.dropLast(3)
            out.add(stem)
            out.add(stem + "e")
            if (stem.length >= 3 && stem[stem.length - 1] == stem[stem.length - 2]) {
                out.add(stem.dropLast(1))
            }
        }

        // Adverbs (-ily, -ly)
        if (cleanWord.endsWith("ily") && cleanWord.length > 4) {
            out.add(cleanWord.dropLast(3) + "y")
        }
        if (cleanWord.endsWith("ly") && cleanWord.length > 3) {
            val stem = cleanWord.dropLast(2)
            out.add(stem)
            out.add(stem + "le")
            out.add(stem + "e")
        }

        out.remove(cleanWord)
        return out.toList()
    }
}
