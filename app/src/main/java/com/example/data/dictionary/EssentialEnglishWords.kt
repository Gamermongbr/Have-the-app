package com.example.data.dictionary

import java.util.Locale

internal object EssentialEnglishWords {

    private val entries: Map<String, DictionaryEntry> by lazy { buildEntries() }

    fun lookup(word: String): DictionaryEntry? {
        val key = word.lowercase(Locale.ROOT).trim()
        return entries[key]
    }

    fun prefixMatches(prefix: String, limit: Int): List<String> {
        val key = prefix.lowercase(Locale.ROOT).trim()
        if (key.length < 2) return emptyList()
        return entries.keys
            .asSequence()
            .filter { it.startsWith(key) }
            .take(limit)
            .toList()
    }

    private fun entry(
        word: String,
        phonetic: String? = null,
        vararg defs: Triple<String, String, String?>,
        related: List<String> = emptyList()
    ): Pair<String, DictionaryEntry> {
        return word.lowercase(Locale.ROOT) to DictionaryEntry(
            word = word,
            phonetic = phonetic,
            matchedQuery = word,
            isInflectedMatch = false,
            meanings = defs.map { (pos, def, ex) ->
                DictionaryMeaning(
                    partOfSpeech = pos,
                    definition = def,
                    example = ex,
                    synonyms = related
                )
            },
            relatedWords = related
        )
    }

    private fun buildEntries(): Map<String, DictionaryEntry> = mapOf(
        entry(
            "are", "/ɑːr/",
            Triple("verb", "Present tense plural and second-person form of 'be', used to describe identity, state, condition, or location.", "People who understand their habits are better prepared to change them."),
            Triple("verb", "Used as an auxiliary verb before a '-ing' verb to describe an ongoing action.", "They are reading the next chapter together."),
            Triple("verb", "Used with a past participle to form passive sentences.", "Good habits are built through small daily steps."),
            related = listOf("be", "is", "am", "were", "exist")
        ),
        entry(
            "is", "/ɪz/",
            Triple("verb", "Third-person singular present tense of 'be', used to express a state, quality, identity, or existence.", "Consistency is the foundation of lasting progress."),
            Triple("verb", "Used before an '-ing' verb to indicate an action happening right now.", "She is writing notes in the margin."),
            related = listOf("be", "are", "was", "remains")
        ),
        entry(
            "am", "/æm/",
            Triple("verb", "First-person singular present tense of 'be', used with 'I' to state identity, condition, or action.", "I am focused on reading one chapter tonight."),
            related = listOf("be", "is", "are")
        ),
        entry(
            "was", "/wɒz/",
            Triple("verb", "First- and third-person singular past tense of 'be', describing a past state or event.", "The decision was simpler than anyone expected."),
            Triple("verb", "Used as an auxiliary verb in the past continuous or passive voice.", "The book was written over five years."),
            related = listOf("be", "were", "is")
        ),
        entry(
            "were", "/wɜːr/",
            Triple("verb", "Past tense plural and second-person form of 'be', describing past states or ongoing past actions.", "Those ideas were discussed in detail earlier."),
            Triple("verb", "Used after 'if' or 'wish' to express hypothetical or imagined situations.", "If every day were effortless, few skills would grow."),
            related = listOf("be", "was", "are")
        ),
        entry(
            "been", "/bɪn/",
            Triple("verb", "Past participle of 'be', used with 'have', 'has', or 'had' to describe a state continuing or completed over time.", "This principle has been tested across many fields."),
            related = listOf("be", "was", "were")
        ),
        entry(
            "being", "/ˈbiːɪŋ/",
            Triple("verb", "Present participle of 'be', showing a temporary condition or ongoing process.", "Being patient makes difficult reading far easier."),
            Triple("noun", "Existence, or a living person or creature.", "A human being adapts rapidly to repeated cues."),
            related = listOf("existence", "person", "creature", "be")
        ),
        entry(
            "the", "/ðə/",
            Triple("determiner", "Used before a noun to point to a specific person, thing, or idea already known or defined.", "Close the book once you finish the page."),
            Triple("determiner", "Used before superlatives and unique nouns to mark something singular or highest in degree.", "This is the clearest explanation in the chapter."),
            related = listOf("this", "that", "a", "an")
        ),
        entry(
            "a", "/ə/",
            Triple("determiner", "Indefinite article used before consonant sounds to refer to one unspecified person or thing.", "A small habit repeated daily compounds over time."),
            Triple("determiner", "Used to mean 'each' or 'per' when stating rates or frequency.", "Read twenty pages a day."),
            related = listOf("an", "one", "the")
        ),
        entry(
            "an", "/ən/",
            Triple("determiner", "Form of 'a' used before vowel sounds to introduce a single unspecified noun.", "An early morning routine sets the tone for the day."),
            related = listOf("a", "one", "the")
        ),
        entry(
            "have", "/hæv/",
            Triple("verb", "To possess, hold, experience, or contain something.", "People who have clear systems waste less willpower."),
            Triple("verb", "Auxiliary verb used with a past participle to form completed tenses.", "We have read half the book already."),
            Triple("verb", "Used with 'to' to express obligation or necessity.", "You have to repeat a cue before it becomes automatic."),
            related = listOf("possess", "own", "hold", "has", "had")
        ),
        entry(
            "has", "/hæz/",
            Triple("verb", "Third-person singular present tense of 'have', indicating possession or completed action.", "Every habit has a cue, craving, response, and reward."),
            related = listOf("have", "had", "possesses", "holds")
        ),
        entry(
            "had", "/hæd/",
            Triple("verb", "Past tense and past participle of 'have', indicating prior possession or past completed events.", "She had already finished the chapter before noon."),
            related = listOf("have", "has", "possessed")
        ),
        entry(
            "do", "/duː/",
            Triple("verb", "To perform, carry out, or complete an action or task.", "What you do repeatedly shapes what you become."),
            Triple("verb", "Auxiliary verb used to form questions, negatives, or strong emphasis.", "Do not confuse motion with real progress."),
            related = listOf("perform", "act", "accomplish", "does", "did")
        ),
        entry(
            "does", "/dʌz/",
            Triple("verb", "Third-person singular present tense of 'do'.", "A tiny improvement rarely does much in one day, yet transforms a year."),
            related = listOf("do", "did", "performs")
        ),
        entry(
            "did", "/dɪd/",
            Triple("verb", "Past tense of 'do', describing a completed action or forming past questions and negatives.", "He did the work quietly without seeking attention."),
            related = listOf("do", "does", "performed")
        ),
        entry(
            "their", "/ðɛər/",
            Triple("determiner", "Belonging to or associated with people, animals, or things previously mentioned.", "The people who don't have their habits handled feel stretched thin."),
            related = listOf("they", "them", "theirs", "our", "your")
        ),
        entry(
            "they", "/ðeɪ/",
            Triple("pronoun", "Subject pronoun referring to two or more people or things previously mentioned, or a person in general.", "When systems align with goals, they reduce daily friction."),
            related = listOf("them", "their", "those")
        ),
        entry(
            "them", "/ðɛm/",
            Triple("pronoun", "Object pronoun referring to people or things previously named.", "Write your goals down and revisit them weekly."),
            related = listOf("they", "their", "those")
        ),
        entry(
            "theirs", "/ðɛərz/",
            Triple("pronoun", "Something belonging to them; used without a following noun.", "That research notebook is theirs."),
            related = listOf("their", "they", "them")
        ),
        entry(
            "this", "/ðɪs/",
            Triple("determiner", "Refers to a specific person, idea, or object close at hand or just mentioned.", "This paragraph captures the core idea of the chapter."),
            Triple("pronoun", "Used to introduce or point to something nearby or currently in focus.", "This is where theory turns into practice."),
            related = listOf("that", "these", "here")
        ),
        entry(
            "that", "/ðæt/",
            Triple("determiner", "Points to a specific person, thing, or idea further away or previously noted.", "That decision shaped the rest of the decade."),
            Triple("conjunction", "Introduces a clause stating a fact, reason, or consequence.", "Research shows that repetition builds neural pathways."),
            related = listOf("this", "those", "which")
        ),
        entry(
            "these", "/ðiːz/",
            Triple("determiner", "Plural form of 'this', pointing to nearby or just-mentioned items.", "These principles apply equally to learning and work."),
            related = listOf("this", "those")
        ),
        entry(
            "those", "/ðoʊz/",
            Triple("determiner", "Plural form of 'that', pointing to specific people or things already referenced.", "Those who track progress stay consistent longer."),
            related = listOf("that", "these", "they")
        ),
        entry(
            "we", "/wiː/",
            Triple("pronoun", "Subject pronoun used by a speaker together with one or more other people.", "We tend to underestimate what compounds slowly."),
            related = listOf("us", "our", "ourselves")
        ),
        entry(
            "us", "/ʌs/",
            Triple("pronoun", "Object pronoun referring to the speaker and one or more others.", "Clear visual cues remind us when to act."),
            related = listOf("we", "our")
        ),
        entry(
            "our", "/aʊər/",
            Triple("determiner", "Belonging to or associated with us.", "Our environment quietly shapes our daily choices."),
            related = listOf("we", "us", "their", "your")
        ),
        entry(
            "you", "/juː/",
            Triple("pronoun", "Refers to the person or people being addressed, or to anyone in general.", "You do not rise to the level of your goals; you fall to the level of your systems."),
            related = listOf("your", "yourself")
        ),
        entry(
            "your", "/jʊər/",
            Triple("determiner", "Belonging to or associated with the person being spoken or written to.", "Design your surroundings so good choices require less effort."),
            related = listOf("you", "our", "their")
        ),
        entry(
            "he", "/hiː/",
            Triple("pronoun", "Refers to a male person or animal previously mentioned or easily identified.", "He reviewed every line carefully before speaking."),
            related = listOf("him", "his", "she")
        ),
        entry(
            "him", "/hɪm/",
            Triple("pronoun", "Object form of 'he', used as the recipient of an action or after a preposition.", "Give him time to finish the passage."),
            related = listOf("he", "his")
        ),
        entry(
            "his", "/hɪz/",
            Triple("determiner", "Belonging to or associated with a male person or animal.", "His notes covered every margin in neat ink."),
            related = listOf("he", "him")
        ),
        entry(
            "she", "/ʃiː/",
            Triple("pronoun", "Refers to a female person or animal previously mentioned.", "She highlighted the key arguments in amber."),
            related = listOf("her", "hers", "he")
        ),
        entry(
            "her", "/hɜːr/",
            Triple("determiner", "Belonging to or associated with a female person or animal.", "Her persistence paid off over time."),
            Triple("pronoun", "Object form of 'she'.", "Ask her which book she recommends."),
            related = listOf("she", "hers")
        ),
        entry(
            "it", "/ɪt/",
            Triple("pronoun", "Refers to a thing, animal, idea, or situation previously mentioned or about to be named.", "Start small and keep it consistent."),
            related = listOf("its", "this", "that")
        ),
        entry(
            "its", "/ɪts/",
            Triple("determiner", "Belonging to or associated with a thing, system, or animal previously mentioned.", "A system reveals its strength under pressure."),
            related = listOf("it", "their")
        ),
        entry(
            "my", "/maɪ/",
            Triple("determiner", "Belonging to or associated with the speaker.", "Reading before sleep is my favorite quiet ritual."),
            related = listOf("me", "mine", "our")
        ),
        entry(
            "who", "/huː/",
            Triple("pronoun", "Introduces a question or clause about which person or people perform an action.", "People who design clear routines conserve mental energy."),
            related = listOf("whom", "whose", "which", "that")
        ),
        entry(
            "whom", "/huːm/",
            Triple("pronoun", "Formal object form of 'who', used after prepositions or as the object of a verb.", "The mentor to whom he dedicated the book changed his outlook."),
            related = listOf("who", "whose")
        ),
        entry(
            "whose", "/huːz/",
            Triple("determiner", "Indicates possession by a person or thing in a question or relative clause.", "Readers whose attention stays steady retain far more."),
            related = listOf("who", "which")
        ),
        entry(
            "which", "/wɪtʃ/",
            Triple("determiner", "Asks for or specifies one or more items from a defined group.", "Choose which passage you want to study next."),
            Triple("pronoun", "Adds identifying or extra information about a thing or idea.", "A delay at every line breaks flow, which ruins listening."),
            related = listOf("that", "what", "who")
        ),
        entry(
            "what", "/wɒt/",
            Triple("pronoun", "Asks for information about something, or means 'the thing(s) that'.", "What gets measured gets managed."),
            related = listOf("which", "how", "why")
        ),
        entry(
            "when", "/wɛn/",
            Triple("conjunction", "At the time that; under the circumstance that.", "Mental fatigue drops when routines become automatic."),
            Triple("adverb", "At what time or on what occasion.", "Decide when and where you will read each day."),
            related = listOf("while", "whenever", "where")
        ),
        entry(
            "where", "/wɛər/",
            Triple("adverb", "In or to what place, position, or situation.", "Notice where your attention drifts as you read."),
            related = listOf("when", "wherever", "there")
        ),
        entry(
            "why", "/waɪ/",
            Triple("adverb", "For what reason or purpose.", "Understanding why a habit sticks helps you reshape it."),
            related = listOf("reason", "cause", "because")
        ),
        entry(
            "how", "/haʊ/",
            Triple("adverb", "In what way, manner, or to what degree.", "How you structure your environment matters more than willpower."),
            related = listOf("way", "manner", "what")
        ),
        entry(
            "with", "/wɪð/",
            Triple("preposition", "Accompanied by, using, having, or characterized by.", "Read complex books with patience and curiosity."),
            Triple("preposition", "Indicating agreement, support, or relationship between things.", "Align your schedule with your natural energy peaks."),
            related = listOf("alongside", "using", "by", "without")
        ),
        entry(
            "without", "/wɪðˈaʊt/",
            Triple("preposition", "In the absence of; lacking or not using something.", "You can improve steadily without burning out."),
            related = listOf("lacking", "minus", "with")
        ),
        entry(
            "within", "/wɪðˈɪn/",
            Triple("preposition", "Inside the limits, bounds, or period of something.", "Meaning becomes clearer when read within full context."),
            related = listOf("inside", "in", "throughout")
        ),
        entry(
            "from", "/frʌm/",
            Triple("preposition", "Indicates the starting point, source, origin, or separation.", "Wisdom often grows from reflecting on past mistakes."),
            related = listOf("since", "out of", "to")
        ),
        entry(
            "into", "/ˈɪntuː/",
            Triple("preposition", "Indicates movement toward the inside of something, or transformation into a new state.", "Break large ambitions into small daily actions."),
            related = listOf("inside", "toward", "within")
        ),
        entry(
            "onto", "/ˈɒntuː/",
            Triple("preposition", "Moving to a position on the surface of something.", "Write key ideas onto a clean card."),
            related = listOf("upon", "on", "into")
        ),
        entry(
            "upon", "/əˈpɒn/",
            Triple("preposition", "On, or immediately following an event or condition.", "Progress depends upon steady daily repetition."),
            related = listOf("on", "onto", "after")
        ),
        entry(
            "of", "/ʌv/",
            Triple("preposition", "Expresses belonging, composition, measure, or relationship between a part and a whole.", "The compounding effect of small habits is extraordinary."),
            related = listOf("from", "about", "concerning")
        ),
        entry(
            "to", "/tuː/",
            Triple("preposition", "Indicates direction, destination, purpose, or recipient.", "Return to the passage whenever a concept feels unclear."),
            related = listOf("toward", "until", "for")
        ),
        entry(
            "in", "/ɪn/",
            Triple("preposition", "Inside an area, container, timeframe, or condition.", "In the long run, consistency beats intensity."),
            related = listOf("within", "inside", "during")
        ),
        entry(
            "on", "/ɒn/",
            Triple("preposition", "Supported by a surface, scheduled for a time, or concerning a subject.", "Stay focused on the sentence right in front of you."),
            related = listOf("upon", "onto", "about")
        ),
        entry(
            "at", "/æt/",
            Triple("preposition", "Pinpoints an exact location, point in time, rate, or level.", "Read at a comfortable pace that lets ideas sink in."),
            related = listOf("in", "on", "by", "near")
        ),
        entry(
            "by", "/baɪ/",
            Triple("preposition", "Shows the agent performing an action, the method used, or nearness in time or place.", "Complex concepts become clear by breaking them into examples."),
            related = listOf("via", "through", "beside")
        ),
        entry(
            "for", "/fɔːr/",
            Triple("preposition", "Indicates intended purpose, recipient, support, or duration.", "Read for understanding rather than speed alone."),
            Triple("conjunction", "Because or since (literary or formal).", "Keep reading, for the best insights appear near the end."),
            related = listOf("toward", "during", "because")
        ),
        entry(
            "about", "/əˈbaʊt/",
            Triple("preposition", "Concerning or on the subject of something.", "This chapter is about how cues shape behavior."),
            Triple("adverb", "Approximately or nearly.", "Take about fifteen minutes to review your highlights."),
            related = listOf("concerning", "regarding", "around", "nearly")
        ),
        entry(
            "between", "/bɪˈtwiːn/",
            Triple("preposition", "In the space, time, or relationship separating two distinct points or groups.", "Notice the contrast between automatic routines and deliberate effort."),
            related = listOf("among", "amid", "through")
        ),
        entry(
            "among", "/əˈmʌŋ/",
            Triple("preposition", "Surrounded by, included in, or shared by three or more things or people.", "Among modern habits research, environment design stands out."),
            related = listOf("between", "amid", "within")
        ),
        entry(
            "through", "/θruː/",
            Triple("preposition", "Moving in one side and out the other, or by means of an action or process.", "Mastery develops through patient repetition."),
            related = listOf("via", "across", "throughout", "by")
        ),
        entry(
            "throughout", "/θruːˈaʊt/",
            Triple("preposition", "In every part of a place or during the entire course of a period.", "The theme repeats throughout the entire book."),
            related = listOf("during", "across", "within")
        ),
        entry(
            "during", "/ˈdjʊərɪŋ/",
            Triple("preposition", "Throughout the course of or at a point within a period of time.", "Pause during reading to look up unfamiliar terms."),
            related = listOf("throughout", "while", "in")
        ),
        entry(
            "despite", "/dɪˈspaɪt/",
            Triple("preposition", "Without being prevented or stopped by; in spite of.", "Despite early setbacks, consistent learners make steady gains."),
            related = listOf("notwithstanding", "although", "despitefully")
        ),
        entry(
            "against", "/əˈɡɛnst/",
            Triple("preposition", "In opposition to, in contrast with, or pressing onto a surface.", "Compare short-term urges against long-term priorities."),
            related = listOf("versus", "opposing", "beside")
        ),
        entry(
            "and", "/ænd/",
            Triple("conjunction", "Connects words, phrases, or clauses to indicate addition or sequence.", "Read carefully and reflect on how the idea applies."),
            related = listOf("plus", "also", "moreover")
        ),
        entry(
            "but", "/bʌt/",
            Triple("conjunction", "Introduces a contrast, exception, or unexpected turn.", "Motivation starts the work, but habits keep it going."),
            related = listOf("however", "yet", "although")
        ),
        entry(
            "or", "/ɔːr/",
            Triple("conjunction", "Links alternatives, choices, or clarifying restatements.", "Hold or tap any word to read its definition."),
            related = listOf("either", "otherwise", "nor")
        ),
        entry(
            "nor", "/nɔːr/",
            Triple("conjunction", "Used with 'neither' or after a negative clause to mean 'and not'.", "Neither shortcuts nor luck can replace steady practice."),
            related = listOf("neither", "or", "not")
        ),
        entry(
            "yet", "/jɛt/",
            Triple("conjunction", "Nevertheless; despite what has just been stated.", "The method looks simple, yet it requires daily discipline."),
            Triple("adverb", "Up until the present time.", "We have not finished the final chapter yet."),
            related = listOf("however", "nevertheless", "still")
        ),
        entry(
            "if", "/ɪf/",
            Triple("conjunction", "Introduces a condition that must hold for something else to happen.", "If you reduce friction, follow-through becomes far easier."),
            related = listOf("provided", "whether", "unless")
        ),
        entry(
            "because", "/bɪˈkɒz/",
            Triple("conjunction", "For the reason that; explains the cause behind something.", "Habits stick because the brain rewards predictable efficiency."),
            related = listOf("since", "as", "for")
        ),
        entry(
            "although", "/ɔːlˈðoʊ/",
            Triple("conjunction", "In spite of the fact that; introduces a contrasting clause.", "Although progress feels slow at first, results compound quickly."),
            related = listOf("though", "even though", "whereas", "while")
        ),
        entry(
            "though", "/ðoʊ/",
            Triple("conjunction", "Despite the fact that; although.", "Though the book is concise, every paragraph is dense with insight."),
            Triple("adverb", "However; nevertheless (placed at the end of a clause).", "The explanation was brief—it was memorable, though."),
            related = listOf("although", "however", "yet")
        ),
        entry(
            "while", "/waɪl/",
            Triple("conjunction", "During the time that, or whereas (showing contrast).", "Listen calmly while following along on the page."),
            Triple("noun", "A period of time.", "Rest for a while before starting the next section."),
            related = listOf("during", "whereas", "although")
        ),
        entry(
            "whereas", "/wɛərˈæz/",
            Triple("conjunction", "In contrast or comparison with the fact that.", "Goals describe an outcome, whereas systems describe the daily process."),
            related = listOf("while", "although", "conversely")
        ),
        entry(
            "unless", "/ənˈlɛs/",
            Triple("conjunction", "Except on the condition that; if not.", "Little changes unless your daily environment also shifts."),
            related = listOf("except", "if", "until")
        ),
        entry(
            "until", "/ənˈtɪl/",
            Triple("preposition", "Up to the point in time or condition mentioned.", "Keep practicing until the motion feels second nature."),
            related = listOf("till", "before", "unless")
        ),
        entry(
            "since", "/sɪns/",
            Triple("preposition", "From a specified time in the past until now.", "Much has changed since the first edition was printed."),
            Triple("conjunction", "Because; given the fact that.", "Since attention is limited, automate routine tasks."),
            related = listOf("because", "from", "after")
        ),
        entry(
            "could", "/kʊd/",
            Triple("verb", "Past tense of 'can', or used to express possibility, capability, or polite suggestions.", "A single insight could reshape how you approach work."),
            related = listOf("can", "might", "would")
        ),
        entry(
            "would", "/wʊd/",
            Triple("verb", "Expresses conditional outcomes, polite requests, or repeated past habits.", "Without clear feedback, effort would feel aimless."),
            related = listOf("will", "could", "should")
        ),
        entry(
            "should", "/ʃʊd/",
            Triple("verb", "Indicates duty, recommendation, expectation, or sensible next steps.", "First the clear meaning should appear right at the top."),
            related = listOf("ought", "must", "would")
        ),
        entry(
            "might", "/maɪt/",
            Triple("verb", "Expresses possibility or uncertainty.", "A word might carry several distinct meanings across contexts."),
            related = listOf("may", "could", "possibly")
        ),
        entry(
            "must", "/mʌst/",
            Triple("verb", "Expresses strong necessity, obligation, or logical certainty.", "To build endurance, you must increase difficulty gradually."),
            related = listOf("should", "need", "have to")
        ),
        entry(
            "not", "/nɒt/",
            Triple("adverb", "Used to negate or express the opposite of a verb, phrase, or statement.", "Habits do not restrict freedom; they create it."),
            related = listOf("no", "never", "neither")
        ),
        entry(
            "no", "/noʊ/",
            Triple("determiner", "Not any; zero amount or presence of something.", "There is no substitute for deliberate practice."),
            Triple("adverb", "Used to refuse, disagree, or answer negatively.", "No, rush reading rarely helps retention."),
            related = listOf("none", "not", "never")
        ),
        entry(
            "none", "/nʌn/",
            Triple("pronoun", "Not any; not one of a group or amount.", "None of the excuses held up once the data arrived."),
            related = listOf("no", "nothing", "neither")
        ),
        entry(
            "both", "/boʊθ/",
            Triple("determiner", "Referring to two things or people together.", "Both clarity and speed matter when reading aloud."),
            related = listOf("two", "pair", "each")
        ),
        entry(
            "either", "/ˈaɪðər/",
            Triple("determiner", "One or the other of two choices.", "Use either Hold Word or Tap Word while reading."),
            related = listOf("or", "neither", "both")
        ),
        entry(
            "neither", "/ˈnaɪðər/",
            Triple("determiner", "Not one and not the other of two.", "Neither option worked until the design was simplified."),
            related = listOf("nor", "none", "either")
        ),
        entry(
            "each", "/iːtʃ/",
            Triple("determiner", "Every individual one of two or more considered separately.", "Each sentence builds naturally on the previous thought."),
            related = listOf("every", "all", "per")
        ),
        entry(
            "every", "/ˈɛvri/",
            Triple("determiner", "All members of a group considered individually without exception.", "Every small action casts a vote for the person you wish to become."),
            related = listOf("each", "all", "always")
        ),
        entry(
            "all", "/ɔːl/",
            Triple("determiner", "The whole quantity, number, or extent of something.", "All lasting habits begin with a simple cue."),
            related = listOf("every", "entire", "total")
        ),
        entry(
            "some", "/sʌm/",
            Triple("determiner", "An unspecified amount or number of something.", "Some ideas require two readings before they click."),
            related = listOf("several", "few", "part")
        ),
        entry(
            "few", "/fjuː/",
            Triple("determiner", "A small number of items or people (or 'a few' meaning several).", "Few breakthroughs happen overnight."),
            related = listOf("several", "some", "scarce")
        ),
        entry(
            "several", "/ˈsɛvrəl/",
            Triple("determiner", "More than two, though not a large number.", "Look closely when a word has several distinct meanings."),
            related = listOf("some", "multiple", "few")
        ),
        entry(
            "many", "/ˈmɛni/",
            Triple("determiner", "A large number of countable things or people.", "Many words shift subtly depending on context."),
            related = listOf("numerous", "several", "most")
        ),
        entry(
            "much", "/mʌtʃ/",
            Triple("determiner", "A large amount or degree of an uncountable thing.", "How much attention do you give to subtle details?"),
            related = listOf("plenty", "lots", "many")
        ),
        entry(
            "more", "/mɔːr/",
            Triple("determiner", "A greater or additional amount or degree.", "Spend more time with primary sources."),
            related = listOf("greater", "further", "additional")
        ),
        entry(
            "most", "/moʊst/",
            Triple("determiner", "Greatest in amount or degree, or the majority of.", "Most habits run below conscious awareness."),
            related = listOf("majority", "greatest", "mainly")
        ),
        entry(
            "always", "/ˈɔːlweɪz/",
            Triple("adverb", "At all times; on every occasion or continually.", "Clarity should always come before decoration."),
            related = listOf("continually", "forever", "constantly")
        ),
        entry(
            "never", "/ˈnɛvər/",
            Triple("adverb", "At no time in the past or future; not ever.", "Never let friction block your curiosity."),
            related = listOf("not", "rarely", "seldom")
        ),
        entry(
            "already", "/ɔːlˈrɛdi/",
            Triple("adverb", "Before or by now, or earlier than expected.", "You may already recognize the root inside the word."),
            related = listOf("previously", "earlier", "yet")
        ),
        entry(
            "almost", "/ˈɔːlmoʊst/",
            Triple("adverb", "Very nearly; not quite completely.", "Almost half of our daily behaviors are automatic."),
            related = listOf("nearly", "practically", "virtually")
        ),
        entry(
            "perhaps", "/pərˈhæps/",
            Triple("adverb", "Possibly; used to express uncertainty or polite suggestion.", "Perhaps the clearest summary appears in the next paragraph."),
            related = listOf("maybe", "possibly", "probably")
        ),
        entry(
            "therefore", "/ˈðɛərfɔːr/",
            Triple("adverb", "For that reason; consequently.", "The evidence is clear; therefore, we can adjust our strategy."),
            related = listOf("consequently", "thus", "hence", "so")
        ),
        entry(
            "however", "/haʊˈɛvər/",
            Triple("adverb", "Used to introduce a statement that contrasts with what was just said.", "Routine saves energy; however, blind routine stalls growth."),
            related = listOf("nevertheless", "yet", "but", "nonetheless")
        ),
        entry(
            "moreover", "/mɔːrˈoʊvər/",
            Triple("adverb", "As a further point; in addition to what was just stated.", "Moreover, reading aloud reinforces memory retention."),
            related = listOf("furthermore", "additionally", "besides")
        ),
        entry(
            "meanwhile", "/ˈmiːnwaɪl/",
            Triple("adverb", "At the same time; in the intervening period.", "Meanwhile, the underlying pattern quietly compounds."),
            related = listOf("simultaneously", "concurrently", "meantime")
        ),
        entry(
            "otherwise", "/ˈʌðərwaɪz/",
            Triple("adverb", "In a different way, or if that were not the case.", "Simplify your workflow; otherwise, small delays pile up."),
            related = listOf("else", "alternatively", "differently")
        ),
        entry(
            "instead", "/ɪnˈstɛd/",
            Triple("adverb", "As an alternative or replacement.", "Focus on the system instead of chasing quick bursts."),
            related = listOf("rather", "alternatively")
        )
    )
}
