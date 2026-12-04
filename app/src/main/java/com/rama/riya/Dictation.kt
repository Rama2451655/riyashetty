package com.rama.riya

/** Turns raw speech text into clean typed text: spoken punctuation, capital letters, contractions, common spelling slips. */
object Dictation {

    private val fixes = mapOf(
        "dont" to "don't", "cant" to "can't", "wont" to "won't", "didnt" to "didn't", "doesnt" to "doesn't",
        "isnt" to "isn't", "arent" to "aren't", "wasnt" to "wasn't", "werent" to "weren't", "couldnt" to "couldn't",
        "wouldnt" to "wouldn't", "shouldnt" to "shouldn't", "havent" to "haven't", "hasnt" to "hasn't", "hadnt" to "hadn't",
        "im" to "I'm", "ive" to "I've", "thats" to "that's", "whats" to "what's", "youre" to "you're", "theyre" to "they're",
        "alot" to "a lot", "teh" to "the", "recieve" to "receive", "definately" to "definitely", "thier" to "their",
        "wich" to "which", "becuase" to "because", "tommorow" to "tomorrow", "tomorow" to "tomorrow", "seperate" to "separate",
        "occured" to "occurred", "untill" to "until", "wierd" to "weird", "freind" to "friend", "adress" to "address",
        "doesn" to "doesn't", "didn" to "didn't", "couldn" to "couldn't", "wouldn" to "wouldn't", "shouldn" to "shouldn't",
        "lets" to "let's", "hes" to "he's", "shes" to "she's", "theres" to "there's", "heres" to "here's",
        "whos" to "who's", "theyve" to "they've", "weve" to "we've", "youve" to "you've", "youll" to "you'll", "theyll" to "they'll",
        "wont" to "won't", "aint" to "ain't", "accomodate" to "accommodate", "acheive" to "achieve", "apparantly" to "apparently", "beleive" to "believe", "calender" to "calendar",
        "collegue" to "colleague", "commitee" to "committee", "concious" to "conscious", "enviroment" to "environment", "existance" to "existence",
        "foriegn" to "foreign", "goverment" to "government", "grammer" to "grammar", "harrass" to "harass", "immediatly" to "immediately",
        "independant" to "independent", "knowlege" to "knowledge", "liason" to "liaison", "maintainance" to "maintenance", "millenium" to "millennium",
        "neccessary" to "necessary", "necessery" to "necessary", "noticable" to "noticeable", "occassion" to "occasion", "occurence" to "occurrence",
        "persistant" to "persistent", "posession" to "possession", "prefered" to "preferred", "publically" to "publicly", "realy" to "really",
        "refered" to "referred", "relevent" to "relevant", "resistence" to "resistance", "sence" to "sense", "succesful" to "successful",
        "suprise" to "surprise", "tomarrow" to "tomorrow", "truely" to "truly", "usefull" to "useful", "vaccum" to "vacuum", "wether" to "whether",
        "writting" to "writing", "begining" to "beginning", "comming" to "coming", "diffrent" to "different", "excellant" to "excellent",
        "familar" to "familiar", "finaly" to "finally", "hapened" to "happened", "intresting" to "interesting", "managment" to "management",
        "mesage" to "message", "morining" to "morning", "peice" to "piece", "probly" to "probably", "reciept" to "receipt", "recomend" to "recommend",
        "responsability" to "responsibility", "scedule" to "schedule", "shedule" to "schedule", "togather" to "together", "wensday" to "Wednesday",
        "thankyou" to "thank you", "okey" to "okay", "plz" to "please", "pls" to "please", "u" to "you", "ur" to "your", "thx" to "thanks"
    )
    private val fixRegexes = fixes.map { rx("\\b" + it.key + "\\b", RegexOption.IGNORE_CASE) to it.value }

    private val spokenPunct = listOf(
        rx("\\s*\\b(full stop)\\b\\s*", RegexOption.IGNORE_CASE) to ". ",
        rx("\\s+period$", RegexOption.IGNORE_CASE) to ".",
        rx("\\s*\\bcomma\\b\\s*", RegexOption.IGNORE_CASE) to ", ",
        rx("\\s*\\bquestion mark\\b\\s*", RegexOption.IGNORE_CASE) to "? ",
        rx("\\s*\\b(exclamation mark|exclamation point)\\b\\s*", RegexOption.IGNORE_CASE) to "! ",
        rx("\\s*\\bsemicolon\\b\\s*", RegexOption.IGNORE_CASE) to "; ",
        rx("\\s*\\bcolon\\b\\s*", RegexOption.IGNORE_CASE) to ": ",
        rx("\\s*\\b(at the rate|at sign)\\b\\s*", RegexOption.IGNORE_CASE) to "@",
        rx("\\s*\\bdot com\\b", RegexOption.IGNORE_CASE) to ".com",
        rx("\\s*\\b(new line|next line|new paragraph)\\b\\s*", RegexOption.IGNORE_CASE) to "\n"
    )

    /** "Exact words" mode: only the spoken punctuation words become symbols (comma, full stop, question mark, new line ...). No capitals, no spelling or contraction changes. */
    fun punctuationOnly(raw: String, before: String): String {
        var t = raw.trim()
        if (t.isEmpty()) return ""
        for ((re, rep) in spokenPunct) t = t.replace(re, rep)
        t = t.replace(rx("[ \\t]+([,.;:?!])"), "$1")              // no space before punctuation
        t = t.replace(rx("[ \\t]{2,}"), " ").trim(' ')
        if (t.isEmpty()) return ""
        val needSpace = before.isNotEmpty() && !before.last().isWhitespace()
        return if (needSpace && t[0] !in ",.;:?!)\n") " $t" else t
    }

    /** @param before the text that already sits left of the cursor (decides capital letter and spacing). */
    fun polish(raw: String, before: String): String {
        var t = raw.trim()
        if (t.isEmpty()) return ""
        for ((re, rep) in spokenPunct) t = t.replace(re, rep)
        for ((re, rep) in fixRegexes) t = t.replace(re, rep)
        t = t.replace(rx("\\bi('(m|ll|d|ve))\\b"), "I$1").replace(rx("\\bi\\b"), "I")
        t = t.replace(rx("\\s+([,.;:?!])"), "$1")                 // no space before punctuation
        t = t.replace(rx("([,;?!])(?=[A-Za-z])"), "$1 ")          // one space after it
        t = t.replace(rx("[ \\t]{2,}"), " ").trim(' ')
        // capital letter at the start of every sentence
        t = t.replace(rx("([.!?]\\s+|\\n)([a-z])")) { it.groupValues[1] + it.groupValues[2].uppercase() }
        val tb = before.trimEnd(' ', '\t')
        val atStart = tb.isEmpty() || tb.endsWith("\n") || tb.last() in ".!?"
        if (atStart && t.isNotEmpty() && t[0].isLowerCase()) t = t[0].uppercaseChar() + t.substring(1)
        val needSpace = before.isNotEmpty() && !before.last().isWhitespace()
        if (needSpace && t.isNotEmpty() && t[0] !in ",.;:?!)\n") t = " $t"
        return t
    }
}
