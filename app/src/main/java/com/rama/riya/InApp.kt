package com.rama.riya

/**
 * In-app voice control. When you are inside an app, "Hey Dhawni ..." understands that app:
 *   YouTube: go home = phone home screen (say "YouTube home" for YouTube's Home tab), go back, search ..., subscriptions / shorts / library / history ...,
 *            play the second video, full screen, skip ad, like, subscribe, captions, speed 1.5, forward 30 seconds ...
 *   Any app: scroll down / up / to top, tap <button name>, search ... (finds the app's own search box).
 * parse() is a cheap text check done first; run() then looks at the screen (background thread) and returns null when the
 * phrase does not apply here, so the normal phone commands (home screen, back, open app ...) continue as before.
 */
object InApp {
    const val YT = "com.google.android.youtube"

    class Cmd(val kind: String, val arg: String = "", val n: Int = 0)
    /** ytLaunch: null = nothing, "" = open YouTube Home, else search YouTube for that text. */
    class Res(val ok: Boolean, val msg: String, val ytLaunch: String? = null, val speak: Boolean = false)

    // plain "go home" / "go to home screen" = the PHONE's home screen, in every app (YouTube included).
    private val homeRe = rx("^(?:go |press |take me |bring me |show )?(?:back )?(?:to )?(?:the )?(?:my )?home ?(?:screen|page)?(?: please)?$")
    // only when "youtube" is said out loud does home mean YouTube's own Home tab
    private val ytHomeRe = rx("^(?:go |press |take me |bring me )?(?:back )?(?:to )?(?:the )?youtube home(?: screen| page| feed| tab)?$")
    private val phoneHomeRe = rx("^(?:go to |press )?(?:the )?(?:phone|android|main|device) home(?: screen)?$|^(?:exit|leave|close|quit) (?:youtube|the app|this app)$")
    private val backRe = rx("^(?:go |press |navigate )?back$")
    private val searchRe = rx("^(?:search|find|look for|look up)(?: for| about)? (.+?)(?: (?:on|in) (?:youtube|here|this app))?$")
    private val tabRe = rx("^(?:go to |open |show |switch to |take me to )?(?:the |my )?(shorts|subscriptions?|library|you tab|trending|explore|notifications?|downloads?|history|watch later|liked videos?)(?: tab| page| screen)?$")
    private val nthRe = rx("^(?:play|open|click|tap|select|choose|watch)(?: on)?(?: the)? (first|second|third|fourth|fifth|sixth|1st|2nd|3rd|4th|5th|6th|top|number \\d+|\\d+(?:st|nd|rd|th)?) (?:video|result|one|link)$")
    private val seekRe = rx("^(forward|fast forward|skip forward|skip ahead|seek forward|go forward|rewind|skip back|seek back|backward|go back|back)(?: by)?(?: (\\d+|a))?(?: (second|sec|minute|min)s?)?$")
    private val speedRe = rx("^(?:set |change |make )?(?:the )?(?:playback )?speed(?: to)? (\\d(?:\\.\\d+)?|normal)x?$|^normal speed$")
    private val scrollRe = rx("^(?:scroll|page) (down|up)(?: a bit| more| please)?$|^scroll (?:to )?(?:the )?top$|^(?:go to )?(?:the )?top$")
    private val tapRe = rx("^(?:tap|click|press|touch|select) (?:on )?(?:the )?(.+)$")

    fun parse(c0: String): Cmd? {
        val c1 = c0.lowercase().trim(' ', '.', ',', '!', '?')
        if (c1.isEmpty() || c1.length > 90) return null
        val c = QuickTools.numberWordsToDigits(c1)
        if (phoneHomeRe.matches(c)) return Cmd("phonehome")
        if (ytHomeRe.matches(c)) return Cmd("home")
        if (homeRe.matches(c)) return Cmd("phonehome")
        if (backRe.matches(c)) return Cmd("back")
        seekRe.matchEntire(c)?.let {
            val w = it.groupValues[1]
            val num = it.groupValues[2]
            if ((w == "go back" || w == "back") && num.isEmpty()) return@let          // plain back is handled above
            var secs = when (num) { "" -> 10; "a" -> 1; else -> num.toIntOrNull() ?: 10 }
            val unit = it.groupValues[3]
            if (unit.startsWith("min")) secs *= 60
            val fwd = w.contains("forward") || w.contains("ahead")
            return Cmd("seek", if (fwd) "fwd" else "back", secs.coerceIn(5, 600))
        }
        searchRe.matchEntire(c)?.let { return Cmd("search", it.groupValues[1].trim()) }
        nthRe.matchEntire(c)?.let {
            val w = it.groupValues[1]
            val n = when (w) { "first", "1st", "top" -> 1; "second", "2nd" -> 2; "third", "3rd" -> 3; "fourth", "4th" -> 4; "fifth", "5th" -> 5; "sixth", "6th" -> 6
                else -> rx("\\d+").find(w)?.value?.toIntOrNull() ?: 1 }
            return Cmd("nth", "", n.coerceIn(1, 12))
        }
        tabRe.matchEntire(c)?.let { return Cmd("tab", it.groupValues[1]) }
        speedRe.matchEntire(c)?.let { return Cmd("speed", if (c == "normal speed") "normal" else it.groupValues[1]) }
        scrollRe.matchEntire(c)?.let { return Cmd("scroll", if (c.contains("top")) "top" else it.groupValues[1]) }
        when (c) {
            "full screen", "fullscreen", "go full screen", "go fullscreen", "make it full screen", "enter full screen" -> return Cmd("fullscreen")
            "exit full screen", "exit fullscreen", "leave full screen", "minimize", "minimise", "small screen" -> return Cmd("exitfull")
            "skip ad", "skip ads", "skip the ad", "skip the ads", "skip add" -> return Cmd("skipad")
            "like", "like this video", "like video", "like it", "thumbs up" -> return Cmd("like")
            "dislike", "dislike this video", "dislike video", "thumbs down" -> return Cmd("dislike")
            "subscribe", "subscribe to this channel", "subscribe to channel", "subscribe channel" -> return Cmd("subscribe")
            "unsubscribe", "unsubscribe from this channel", "unsubscribe channel" -> return Cmd("unsubscribe")
            "save", "save video", "save this video", "save to watch later", "add to watch later" -> return Cmd("save")
            "share", "share video", "share this video" -> return Cmd("share")
            "comments", "show comments", "open comments", "read comments" -> return Cmd("comments")
            "captions", "subtitles", "cc", "closed captions", "turn on captions", "turn off captions", "turn on subtitles", "turn off subtitles",
            "captions on", "captions off", "subtitles on", "subtitles off" -> return Cmd("captions")
        }
        tapRe.matchEntire(c)?.let { return Cmd("tap", it.groupValues[1].trim()) }
        return null
    }

    private fun launcherLike(pkg: String?): Boolean =
        pkg == null || pkg.contains("launcher") || pkg == "com.android.systemui" || pkg.contains("quickstep")

    /** Runs on a background thread. null = this phrase is not for the app in front: carry on with the normal commands. */
    fun run(acc: RiyaAccessibility, pkg: String?, cmd: Cmd): Res? {
        val yt = pkg == YT
        when (cmd.kind) {
            "phonehome" -> {
                acc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                return Res(true, "Phone home screen")
            }
            "home" -> {
                if (!yt) return null
                exitFull(acc)
                if (tabClick(acc, listOf("home"), listOf("home tab", "home, tab"))) return Res(true, "YouTube Home")
                return Res(true, "Opening YouTube Home", "")
            }
            "back" -> {
                if (!yt) return null
                acc.back()
                return Res(true, "Back")
            }
            "search" -> {
                if (yt) return Res(true, "Searching YouTube for " + cmd.arg, cmd.arg, true)
                return genericSearch(acc, pkg, cmd.arg)
            }
            "scroll" -> {
                if (launcherLike(pkg) || acc.isGuarded(pkg)) return null
                if (cmd.arg == "top") { for (i in 0 until 6) { acc.scrollFeed(false); acc.pause(260) }; return Res(true, "Top") }
                val ok = acc.scrollFeed(cmd.arg == "down")
                return Res(ok, if (ok) "Scrolled " + cmd.arg else "I could not scroll here.")
            }
            "tap" -> {
                if (launcherLike(pkg) || acc.isGuarded(pkg)) return null
                val t = cmd.arg
                if (t.isEmpty()) return null
                val ok = acc.clickLabel(listOf(t), true) || acc.clickLabel(listOf(t), false)
                return if (ok) Res(true, "Tapped $t") else null
            }
        }
        if (!yt) return null
        when (cmd.kind) {
            "tab" -> return youtubeTab(acc, cmd.arg)
            "nth" -> {
                val ok = acc.clickNthVideo(cmd.n)
                return Res(ok, if (ok) "Opening video " + cmd.n else "I could not see video number " + cmd.n + " on this screen.")
            }
            "fullscreen" -> return Res(withControls(acc) { acc.clickLabel(listOf("enter fullscreen", "full screen", "fullscreen"), false) }, "Full screen").orFail("I could not find the full screen button.")
            "exitfull" -> {
                val ok = withControls(acc) { acc.clickLabel(listOf("exit fullscreen", "exit full screen", "minimize"), false) } || acc.back()
                return Res(ok, "Exited full screen")
            }
            "skipad" -> {
                val ok = acc.clickLabel(listOf("skip ad", "skip ads"), false) || acc.clickPrefix(listOf("skip"))
                return Res(ok, if (ok) "Skipped the ad" else "There is no skippable ad right now.")
            }
            "like" -> return Res(acc.clickPrefix(listOf("like this video", "like")), "Liked").orFail("I could not find the like button.")
            "dislike" -> return Res(acc.clickPrefix(listOf("dislike this video", "dislike")), "Disliked").orFail("I could not find the dislike button.")
            "subscribe" -> {
                if (acc.screenHasPrefix(listOf("subscribed to", "subscribed"))) return Res(true, "You are already subscribed.", null, true)
                return Res(acc.clickPrefix(listOf("subscribe to", "subscribe")), "Subscribed").orFail("I could not find the subscribe button.")
            }
            "unsubscribe" -> {
                if (!acc.clickPrefix(listOf("subscribed to", "subscribed"))) return Res(false, "You are not subscribed to this channel, or I could not find the button.")
                acc.pause(800)
                acc.clickLabel(listOf("unsubscribe"), true)
                acc.pause(700)
                acc.clickLabel(listOf("unsubscribe"), true)
                return Res(true, "Unsubscribed")
            }
            "save" -> return Res(acc.clickPrefix(listOf("save to playlist", "save")), "Save menu opened").orFail("I could not find the save button.")
            "share" -> return Res(acc.clickPrefix(listOf("share")), "Share menu opened").orFail("I could not find the share button.")
            "comments" -> return Res(acc.clickLabel(listOf("comments"), false), "Comments").orFail("I could not find the comments.")
            "captions" -> return Res(withControls(acc) { acc.clickLabel(listOf("closed captions", "captions", "subtitles"), false) }, "Captions toggled")
                .orFail("I could not find the captions button.")
            "speed" -> {
                val want = if (cmd.arg == "normal") "normal" else cmd.arg
                var ok = withControls(acc) { acc.clickLabel(listOf("more options", "settings"), false) }
                if (ok) { acc.pause(700); ok = acc.clickLabel(listOf("playback speed"), false) }
                if (ok) {
                    acc.pause(700)
                    ok = if (want == "normal") acc.clickLabel(listOf("normal", "1x", "1.0x"), false)
                         else (acc.clickLabel(listOf(want + "x", want), true) || acc.clickLabel(listOf(want + "x"), false))
                }
                return Res(ok, "Speed " + (if (want == "normal") "normal" else want + "x")).orFail("I could not change the speed.")
            }
            "seek" -> {
                val times = Math.max(1, cmd.n / 10)
                val ok = acc.seek(cmd.arg == "fwd", times)
                return Res(ok, (if (cmd.arg == "fwd") "Forward " else "Back ") + cmd.n + " seconds").orFail("I could not jump in the video.")
            }
        }
        return null
    }

    private fun Res.orFail(msg: String): Res = if (ok) this else Res(false, msg)

    /** YouTube hides the buttons while a video plays: tap the video once to show them, then press. */
    private fun withControls(acc: RiyaAccessibility, press: () -> Boolean): Boolean {
        if (press()) return true
        acc.tapAt(0.5f, 0.22f)
        acc.pause(550)
        return press()
    }

    private fun exitFull(acc: RiyaAccessibility) {
        if (acc.screenHas(listOf("exit fullscreen", "exit full screen"))) { acc.clickLabel(listOf("exit fullscreen", "exit full screen"), false); acc.pause(500) }
    }

    /** Presses a bottom-bar tab; if the player covers the bar, goes back (minimises the player) and tries again. */
    private fun tabClick(acc: RiyaAccessibility, exact: List<String>, contains: List<String>): Boolean {
        for (i in 0 until 4) {
            if (acc.clickLabel(exact, true) || acc.clickLabel(contains, false)) return true
            acc.back()
            acc.pause(650)
        }
        return false
    }

    private fun youtubeTab(acc: RiyaAccessibility, name: String): Res {
        exitFull(acc)
        val n = name.trim()
        val first = when {
            n.startsWith("shorts") -> listOf("shorts")
            n.startsWith("subscription") -> listOf("subscriptions")
            n == "library" || n == "you tab" -> listOf("you", "library")
            n == "notifications" || n == "notification" -> listOf("notifications")
            n == "trending" || n == "explore" -> listOf("explore", "trending")
            else -> listOf("you", "library")          // downloads, history, watch later, liked videos live under You
        }
        val ok = tabClick(acc, first, first.map { "$it tab" })
        if (!ok) return Res(false, "I could not find the $n tab.")
        val item = when {
            n.startsWith("download") -> "downloads"
            n == "history" -> "history"
            n == "watch later" -> "watch later"
            n.startsWith("liked") -> "liked videos"
            else -> null
        }
        if (item != null) {
            acc.pause(1000)
            val ok2 = acc.clickLabel(listOf(item), false)
            return if (ok2) Res(true, "Opened $item") else Res(false, "I opened You, but could not find $item.")
        }
        return Res(true, "Opened " + first[0])
    }

    /** "search ..." in any other app: use its search box (or its search button first), type, press search. null = no search box found. */
    private fun genericSearch(acc: RiyaAccessibility, pkg: String?, q: String): Res? {
        if (launcherLike(pkg) || acc.isGuarded(pkg) || q.isBlank()) return null
        var ed = acc.editableNode(listOf("search", "find", "query"))
        if (ed == null) {
            if (!acc.clickLabel(listOf("search", "search icon", "search button", "find"), true)) return null
            acc.pause(950)
            ed = acc.editableNode(emptyList())
        }
        if (ed == null) return null
        if (!acc.setText(ed, q)) return null
        acc.pause(450)
        val submitted = acc.submit(ed) || acc.clickLabel(listOf("search"), true)
        return Res(true, if (submitted) "Searching for $q" else "Typed $q. Press search.", null, true)
    }
}
