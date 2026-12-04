VERSION 7.1 ("Hey Siri" always answers)
- FIXED: "Hey Siri." (with a full stop, as some engines write it) was treated as the command "." and got no answer. "Hey Siri, hey Siri" was treated as a question about "siri". Both now simply answer "Yes?".
- FIXED: the instant "Yes?" clip could stay silent (phone sound muted for the "no ding" trick, or an empty recording). It now un-mutes first, checks the media volume, refuses clips that contain no sound, and falls back to normal speech whenever the clip cannot be played.
- FIXED: the final speech result no longer stays silent when she is busy: it answers with normal speech.
- FASTER: a bare "Hey Siri" / "Hey <name>" is no longer sent to the online transcriber first (that waited up to 2.4 s); it is answered at once.
- Google's recogniser is now also told "hey siri" and "siri", so it prefers those words.
- Tested by replaying the real wake code on 21 phrases (hey siri / hi siri / hay siri / ok siri / hey sri / hey see ree / hey dhawni / hey dhwani / with and without punctuation / twice in a row / followed by a command): all route correctly. What needs a real phone (sound, microphone, calls, WhatsApp ...) could not be run here.

VERSION 7.0 (instant "Hey Siri / Hey Dhawni" reply)
- INSTANT REPLY: "Yes?" / "I'm listening." / "Go ahead." are recorded once with the phone's own voice (and re-recorded whenever you change voice) and kept in memory (new file FastAck.kt). When the wake phrase is heard the clip starts about 30 ms later; before, the speech engine had to start up first (a few hundred ms, over a second with a network voice).
- NEVER CUTS YOUR COMMAND: the reply waits 0.24 s after the wake phrase; if more words arrive ("Hey Siri, call Vinod") it is cancelled and the command is simply carried out. The buzz and the voice panel still appear at once.
- NO DOUBLE "Yes?": the instant reply is remembered, so the final speech result for the same call does not answer a second time.
- QUIET START: the "Hi, I am ... I am listening." greeting on start is gone again; one tiny buzz means ready.
- Telugu users and the first seconds after start (clips not recorded yet) fall back to normal speech.
- Tested here without a phone: spelling fixer (cal -> call, opne -> open, increse -> increase ...) and the Hey Siri patterns (fires on "hey siri", "hi siri", "ok siri", waits on "hey siri call vinod") all pass. Everything that needs a real phone could not be run here.

VERSION 6.9 (new name: Dhawni)
- The app and the voice assistant are now called Dhawni ("Hey Dhawni"): app name, Accessibility entry, Quick Settings tiles, notifications and every message. Everyone is moved to the new name once on this update (change it any time in Settings).
- Wake word: also accepts the likely spellings dhwani, dhvani, dawani, dhawani, dhavani, dhauni, dwani ... and "Hey Dhawni, hang up" works as before.
- Pronunciation: on screen it is "Dhawni", but when she says her own name the speaker is told "Dhwani", which the English voices read much closer to the real sound.
- Unchanged: Alexa-like voice and replies, earbuds keep full volume, no beeps, call guard.

VERSION 6.8 (Alexa-like voice, clearer hearing, quieter, earbuds keep full volume)
- ALEXA-LIKE VOICE: answers are phrased like Alexa (warm, short, answer first, "Okay.", "Calling Vinod.", "Playing it now.") in the normal, search, streaming and Live brains. Speaking voice is a little slower and lower (rate 0.97, pitch 0.96) and everyone is switched once to the Auto voice. Amazon's real Alexa voice cannot be installed on Android; open Settings > Choose voice and tap the starred voices to hear the closest ones and pick your favourite.
- HEARING FROM FAR: the software boost for a distant voice goes from 12x to 24x (target level raised a little); it only grows while real speech is present, so silence and a close voice are not distorted. Google's recogniser now returns 10 alternatives instead of 5 and waits 0.9 s (was 0.65 s) before deciding you finished, so a short thinking pause no longer cuts a sentence in half.
- WORDS CAUGHT CORRECTLY: Google is told about ~40 more command phrases (turn on wifi, set timer for, send whatsapp message to, answer the call ...) so it prefers them to similar sounding words; the spelling fixer learned about 60 more mis-hearings (opne/oben, cal/kal, answr, rejet, increse, recod, cancle, wi-fi, bluetuth, volumn ...). "cal vinod" becomes "call vinod", "opne youtube" becomes "open youtube".
- EARBUDS KEEP FULL VOLUME: with earbuds connected she now records from the PHONE microphone only (unless you switched on "Use earbuds microphone"). Before, Android could open the earbuds' microphone, which puts them in low-volume call mode while Juliate listens.
- NO BEEP / TICK: the listening "ding" that Google plays each time it restarts is also silenced on the earbuds' own sound channel and the call channel (before only the notification, system and media channels were silenced). Each channel is handled separately so a phone without one of them cannot stop the others from being silenced.
- NOTE: written without the full libraries; if the GitHub build shows a Kotlin error, the first error line names the file.

TUNED for Realme Narzo 70x: answer / reject now tries, in order: tapping the Answer / Decline button, a sideways swipe, dragging the round Google Phone handle up (answer) or down (reject), then more swipe heights, then the phone's own answer / end call.
Realme tip: Settings > Apps > Juliate > Battery usage > Allow background activity, Auto-start ON, and lock Juliate in the recent-apps list, otherwise Realme stops it and calls are not screened.

NEW: call guard, polite busy message, missed-call memory, swipe answer / reject
- Unknown number: Juliate answers for you (speakerphone), says she is your assistant and asks who is calling and why. A real person with a real reason hears "please hold" and your phone rings loudly + shows a heads-up "Take call" (lifting the phone to your ear also counts). If you do not take it within 35 seconds she says you are not available and hangs up. Sales, loan, credit card, insurance, Jio / Airtel / Vi / BSNL, survey, lottery and scam calls get a polite "not interested" and a hang-up; robot / recorded messages and silent calls are hung up on at once. The caller's words are checked online with Gemini when there is internet, otherwise by on-phone keyword rules.
- Saved contact calling and you do not answer for about 22 seconds: she answers and says that you are busy, or the surrounding noise stopped you hearing, and that you will definitely call back, then hangs up.
- Missed calls are remembered (last 60) and she reminds you: a minute after the call, whenever you unlock the phone, then every 10 minutes while the screen is on (6 times). Say "missed calls" or "who called" to hear them, "clear missed calls" to stop the reminders. Spam she blocked is not reminded (she tells you the count when you ask).
- "Answer" now swipes the call screen right (or taps the Answer button on a call banner); "reject" swipes left. If the swipe does not work in 5 attempts the phone's own answer / end call is used.
- Settings > Hearing: three switches (Call guard, Busy message, Swipe answer), all ON by default.
- LIMITS: Android gives apps no direct access to call audio. The guard talks through the speakerphone and hears the caller through the microphone, so it depends on the phone allowing the mic during a call and on a quiet room. Needs the Phone permission (answer calls), Contacts permission (otherwise no one is screened) and the Accessibility service for swipes. Written without a compiler.

FIX: answers only after "Hey <name>", goes back to silent after each answer
- ROOT CAUSE of answers to nonsense: the Gemini Live chat stayed open (microphone on) for up to 2 minutes and Gemini answered any sound. Now Live ends by itself 8 seconds after Gemini finished answering and you said nothing more (then "Hey <name>" is needed again), and 25 seconds after being woken if you say nothing. Live is told to stay silent for noise, music, TV or people talking to each other. Works the same on the lock screen and after unlock.
- First time: say "Hey <name>" (the name in Profile, e.g. Juliate; set it to Siri if you want to say "Hey Siri"). While she is talking with you (a few seconds after each answer) no name is needed.
- Nothing is sent to Google unless her name was heard or you are inside that conversation, so talk, TV and noise are never sent and never answered.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

FIX: Google online hearing through the phone mic (no ding, music/videos/earbuds untouched)
- Why: Google's own listener (SpeechRecognizer) always plays a start/stop ding, takes the speaker away from music and videos (they pause or go quiet) and switches Bluetooth earbuds to phone-call quality. None of that can be switched off from an app.
- Now: the phone's own microphone records you silently (the existing on-phone ears only find where a sentence starts and ends), and the finished sentence is sent to Google (Gemini speech-to-text, online) which gives the text. Names from your contacts are sent as hints, Telugu / Hindi / English mixed speech is written in its own script. No listening beep, no volume change, the earbuds stay in music quality, and Voice Match works all the time (it uses the same recording).
- With no internet, or if Gemini does not answer within 3.5 seconds, the on-phone words are used for that sentence (nothing is lost). A sentence Google says has no speech is ignored (TV / video voices), unless her name was heard.
- While a video / song plays only her name + a command is accepted, as before; "next", "previous", "pause", "stop" still act instantly (not sent online).
- Limit: at most 20 online transcriptions per minute (free Gemini quota); beyond that the on-phone words are used.
- Settings > Hearing > "Google online hearing, silent" (ON by default, needs the Gemini key). The older "Voice Match strict" and "Earbuds keep music clear" switches are no longer needed and were removed.
- Typing by voice, Gemini Live and calls work as before.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

FIX: online hearing with Voice Match, no listening ding, earbuds stay clear
- Voice Match no longer forces on-phone (offline) hearing: Google online hearing stays on. Your voice is still checked on the lock screen, when the screen is off, while a video plays and when there is no internet (the on-phone ears are the only ones that can check a voice). Settings > Hearing > "Voice Match strict" brings back the old always-on-phone behaviour.
- Listening ding: besides the notification and system sounds, the MEDIA stream is now muted around every start AND end of a Google listening session (900 ms / 700 ms), only when no music is playing, so no song or earbud sound is ever cut. Her own voice un-mutes it first, so her replies are never muted.
- Earbuds: Google's recogniser switches Bluetooth earbuds to phone-call quality (volume drops while it listens). While Bluetooth earbuds are connected she now hears you with the phone's own microphone (on-phone ears) and the earbuds stay in music quality. Settings > Hearing > "Earbuds: keep music clear" (ON by default; OFF = Google hearing with earbuds; "Use my earbuds microphone" still works as before). Switches by itself within 2 seconds when earbuds are connected or removed.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

FIX: silent mic + loud Live on earbuds
- Silent listening (Settings > Hearing, ON by default): the speech engine's start "ding" is muted for half a second around each restart (it restarts every few seconds, which was the repeated beep), and the microphone no longer buzzes / ticks the vibration motor.
- Gemini Live with Bluetooth or wired earbuds: it no longer opens the "call" microphone, which switched earbuds to phone-call quality and made everything very quiet. The phone mic hears you and the earbuds stay in music quality. Gemini's voice is also boosted (2x on earbuds, 1.4x otherwise) with clipping protection.
- With "Use my earbuds microphone" ON, Live still uses the call mic (needed for the earbud mic) but the voice boost applies.

VERSION 6.7 (accurate movies, series and entertainment answers)
- Questions about movies, upcoming releases, Telugu cinema, web series, OTT, box office, trailers, cast, songs (English, Telugu and Hindi words) always use live Google Search with today's date, give exact titles and release dates, skip anything it cannot confirm, are never answered from memory or Wikipedia, and are not cached.

VERSION 6.6 (search every question, faster answers)
- SEARCH: every question you ask is now answered with live Google Search (Profile > Quick preferences > Search the web for every question; turn off for faster casual chat without search).
- SPEED: if Google has not started speaking after 3.5 seconds, a keyless web answer (Wikipedia / DuckDuckGo / weather) is raced in parallel and spoken if it arrives first. Answers are a little shorter (finish sooner). Asking the same question again within 5 minutes is answered instantly from memory (not for news, scores, prices or weather).
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 6.5 (theme everywhere, more options, unit conversion)
- THEMES: tint colour, titles, nav highlight, buttons, chat bubbles and progress rings on every screen now follow the chosen theme.
- VOICE: "convert 10 kilometers to miles", "convert 70 fahrenheit to celsius" (km/miles, kg/pounds, cm/inches, meters/feet, litres/gallons, C/F) answered offline.
- SETTINGS: Profile > Quick preferences: "Vibrate lightly when I tap" and "Skip the start-up animation" (both in backup).

VERSION 6.4 (smarter battery, voice theme control)
- BATTERY: the animated background now stands still by itself when the battery is 15% or less and not charging (Profile > Quick preferences > Still background when battery is low turns this off). Also in Battery Saver as before.
- VOICE: "Hey Juliate change theme" goes to the next theme; "set theme to violet / sunset / forest / black / ocean" picks one.
- LOOK: the start-up screen title and glow now follow the chosen theme.
- SETTINGS: theme, background animation and the new switch are included in Export/Import backup.

VERSION 6.3 (5 selectable themes)
- THEMES: Profile > Theme lets you pick one of 5 looks: Ocean Night (the old default), Violet Dream, Sunset Ember, Emerald Forest, Pure Black.
  The choice is saved, changes the animated background, glass cards, buttons and the mic ring on every screen, and is part of Export/Import backup.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 6.2 (inside-app voice control: YouTube and every app)
- YOUTUBE: while in YouTube say "Hey Juliate ..." :
  go home / home screen / back to home = YouTube Home (not the phone's; if a video covers the bar it minimises it first)
  go back / back = one step back (no longer turned into "previous reel")
  phone home / exit youtube = the phone's home screen
  search <words> / find <words> = YouTube search results straight away
  play the first / second / 3rd video, open number 4 = opens that video card on the screen
  subscriptions, shorts, library / you tab, history, liked videos, watch later, downloads, notifications = that tab or list
  full screen, exit full screen, skip ad, like, dislike, subscribe, unsubscribe, save, share, comments, captions
  speed 1.5 / speed normal, forward 30 seconds, rewind 10 seconds (double-taps the video, 10 s per tap)
- ANY APP: scroll down / scroll up / scroll to top, tap <button name> (presses the button or tab with that label), search <words> (uses the app's own search box or search icon, types and presses search; Android 11+ presses the keyboard's search key).
- SAFETY: voice taps and scrolling are never sent inside banking / payment apps (the same list as Pay Guard). Voice Match still decides whose voice counts.
- When a phrase does not apply to the app in front (for example "go home" outside YouTube) the normal phone commands run exactly as before.
- Buttons are found by their on-screen label, so a very different YouTube layout or language can hide one; the app then says it could not find that button.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 6.1 (Juliate, live premium background, hang up and next fixes)
- NAME: the app and the assistant are now called JULIATE ("Hey Juliate"). Existing installs are switched once. Hearing accepts the usual mis-hearings (Juliet, Juliette, Julia, Julie at, Julieta ...). Without "Hey Juliate" the assistant stays calm and does nothing, as before. You can still change the name in Settings or Profile.
- BACKGROUND: new live premium background. Obsidian black with slowly breathing royal-indigo, amethyst, rose-gold, sapphire and aurora-teal light, flowing aurora curtains, champagne-gold light shafts and corner brackets, a drifting constellation network that links nearby points, twinkling stars and sparkles, sonar ripples, rotating gold HUD arcs and a shooting star every few seconds. Built without per-frame allocation, about 33 fps, stops by itself when the screen is hidden. Profile > Quick preferences > Animated background turns it off (still picture) to save battery.
- IN A CALL: a lone "hang up", "hang up the call", "end the call", "cut the call", "disconnect" now ends the call without saying the name (whole sentence only, so normal talking cannot trigger it). "Hey Juliate hang up" still works too.
- REELS / VIDEOS / MUSIC: a lone "next", "previous", "next reel", "skip", "swipe up" and "play next song" / "previous song" are now obeyed while sound is playing, whether or not the reels screen was detected. (Before, a missed reels-screen detection or a playing sound made them silent.) Pause / play / mute still need the name, so a video's own voices cannot stop it.
- Profile > Quick preferences > "Obey a lone next / previous / hang up without my name" switches this off if a video ever triggers it. Voice Match, if on, still checks it is your voice.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 6.0 (reminders, find my phone, Notes tile)
- REMINDERS that really fire: "remind me to call mom at 6 pm", "remind me in 10 minutes to drink water", "remind me tomorrow at 7 am to ...", "remind me every day at 8 am to take my medicine", "set a reminder to ... at 5 30". Number words work (six thirty pm). At the time you get a high-priority notification, even if the app is closed. Exact alarm-clock alarms: no extra permission. Reminders are saved and put back after a phone restart (RECEIVE_BOOT_COMPLETED). "what are my reminders" reads them, "cancel my reminders" removes them all. Allow notifications in Setup so they can show.
- FIND MY PHONE: "find my phone" / "where are you" plays a loud alert for about 10 seconds (alarm volume is raised for that time and put back).
- NOTES TILE: add "Notes" to Quick Settings (swipe down twice, pencil icon, drag Notes up) for one-tap access to the Notes screen.
- Fix: spoken "six thirty" is now read as 6 and 30, not 36.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 5.9 (new features: notes, calculator, quick tools)
- VOICE NOTES: "take a note, buy milk", "note down ...", "write down ...", "remember that ...", "read my notes", "read my last note", "how many notes", "delete my last note", "clear my notes". Notes stay on this phone. New Notes screen (Home > avatar > Open notes): newest first, add by typing, Copy, Delete, Share all, Clear all.
- CALCULATOR: "calculate 25 times 4", "what is 100 divided by 8", "15 percent of 800", "square root of 144", "12 squared", brackets and powers. Number words work (twenty five, two hundred, two lakh), so it also works with on-phone hearing. Needs no internet.
- COIN / DICE / RANDOM: "flip a coin", "roll a dice", "pick a number between 1 and 50".
- BATTERY: "battery level" says the percentage and whether it is charging.
- DAILY BRIEFING: "good morning" (or afternoon / evening, "daily briefing", "brief me") says the time, date, battery and number of notes.
- All of the above run before the normal command flow and need no internet, no API key and no extra permission. Profile shows the list and an Open notes button; Features has a new "Notes, maths and quick tools" card.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 5.8 (high-glow background + full voice training)
- BACKGROUND: much brighter. Electric-blue, violet, hot-magenta, cyan, purple and teal light orbs blended like real light, diagonal light beams, a starfield with sparkle stars, glowing HUD rings, corner brackets, a faint tech grid and a soft vignette so text stays readable. Drawn once into a bitmap, so it costs almost no battery. Glass cards have a brighter glowing edge.
- VOICE MATCH: Full training is now 14 phrases (wake name, short and long commands, numbers, alarm, WhatsApp, weather, lock) and Quick setup is 6 phrases (about 20 seconds). Every phrase has a coaching line (softer, louder, closer, further, slower) so the voice print works in many conditions, not only in a quiet room.
- Improve accuracy adds 6 more phrases; up to 24 samples are kept.
- A Voice print quality score (0 to 100) is shown when training ends and on the Voice Match screen, with excellent / good / fair advice.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 5.7 (speed + advanced Profile)
- PROFILE: tap the round avatar at the top right of Home. Shows your level (Newcomer > Regular > Power user > Commander > Legend), commands total / today, day streak and best streak, a Readiness score ring with one-tap fixes (microphone, Accessibility, Voice Match, PIN, Gemini key, battery), edit your name and the assistant name, quick switches for the main options, Export / Import of your settings (names, languages and switches only: API keys, PIN, voice print and history are never included), Clear history and Reset settings.
- SPEED: every spoken command used to compile 30+ regular expressions; each pattern is now compiled once and cached (rx() in Perf.kt), so commands are matched faster and with less garbage-collection pause.
- SPEED: the conversation history is saved 0.8 s after the last change on a background thread instead of rewriting everything on every streamed word; it is also saved when the app goes to the background.
- SPEED: the Features and Settings tabs are built the first time you open them, so the app opens noticeably faster. Start works even if Settings was never opened.
- SPEED: the deep-space background is drawn once into a bitmap, then a single blit per frame instead of four gradients and about 60 grid lines.
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 5.6 (sharper spelling auto-correct, faster matching, online hearing only)
- ONLINE FIRST: Settings > Hearing > "Online hearing first" (ON by default). Google speech is used whenever it can work, even on a weak signal. The on-phone Vosk ears start only where Google cannot hear at all: no internet, during a call, screen off / locked, a video playing (so it is not paused), Voice Lock and Voice Match training. So hearing in calls, on the lock screen, hang-up by voice, music guard and unlock by voice all keep working. Switch it off for the old behaviour (weak signal also uses on-phone hearing).
- SpeechFixer: the first word now also uses a list of common mis-hearings (kall/coll -> call, pley -> play, opan -> open, stap -> stop, sent -> send, serch -> search, volum -> volume ...), on top of the sound / spelling match.
- "open instagrm", "launch whatsap", "open camara": the app name right after open / launch / start / run is corrected against 40 common apps.
- Stutter removed: "open open instagram" -> "open instagram".
- Speed: the edit-distance routine no longer allocates a table per comparison, and word sounds are cached, so every recognised phrase is corrected faster.
- TYPING MODE: a pause no longer cuts your sentence into separate pieces (it waits 1.8 s of silence instead of 0.65 s). Short pieces are typed instantly; longer ones are AI-corrected, and the AI's added full stop / capital letter on a half sentence is removed so the text flows as one message.
- TYPING: the grey placeholder of the text box (WhatsApp "Message", "Type a message" ...) is no longer typed in front of your sentence; it is treated as an empty box.
- TYPING EXACT: new switch "Type my exact words only" (ON by default). Typing mode now writes exactly the words heard (just a space between pieces); no AI correction, capital letters, full stops or contractions are applied. Spoken punctuation still works: comma, full stop, question mark, exclamation mark, colon, semicolon, at the rate, dot com, new line. Turn it off to get the old clean-up.
- Payment apps: unchanged on purpose. Banks and UPI apps may block any app with Accessibility ON; Riya does not hide from that check (see Payment app guard).
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 5.5 (everything: neon mic, history, boot screen)
- Neon mic button replaces Start / Stop: tap to start or stop. A glowing ring turns while Nova is listening, thinking or speaking and stands still and dim when stopped. The animation runs only while something is happening.
- History screen (Home > History): glass chat bubbles, blue-violet for you and glass for Nova, with times, newest at the bottom, Clear button. Only things said to Nova are saved, the last 60, on this phone only.
- Start-up screen: neon name, scanning bar and short status lines (voice engine, Voice Match state, ready), then it fades away. Shown once each time the app opens.
- Home has a second tile row: History and Setup.

VERSION 5.4 (HUD and reactive glow)
- Glow halo behind the Siri wave that changes colour with the assistant state: blue idle, cyan listening, violet thinking, pink speaking (fades between them, no continuous animation).
- HUD strip on Home in monospace neon: HEARING (offline / Google), SIGNAL (strong / weak / none) and BATTERY (green, amber, red).
- Tab bar: the selected tab glows cyan inside a soft neon pill.

VERSION 5.3 (futuristic look)
- New deep-space background on every screen: dark navy gradient with soft blue, violet and cyan glows and a faint tech grid. Fully static, so no battery cost.
- Frosted-glass cards and cells with a thin cyan edge; recessed glass fields and controls; primary buttons are a blue-violet-magenta neon gradient.
- Glowing gradient title, glowing status text, translucent tab bar with a neon hairline, transparent status and navigation bars.
- Same look on the Voice Match screen.

VERSION 5.1 (real Voice Match training screen)
- New screen: Settings > Voice Match > "Open Voice Match". iOS Settings look with a large title, grouped cells, an iOS switch and a segmented Strict / Normal / Relaxed control.
- "Set up Voice Match" works like Set Up Hey Siri: one simple phrase at a time ("Hey Nova", "Hello Nova", "Open the camera", "Play some music" ...), live Siri wave, progress dots, haptic feedback, "Got it" after each phrase. 8 phrases.
- Quality checks while training: the phrase must be heard clearly, you must say the phrase shown (lenient for accents), and every phrase must sound like the same voice as the earlier ones, so another person talking during training is rejected.
- "Improve accuracy" adds 5 more phrases to the saved voice print (keeps the newest 16 samples).
- "Test my voice": say anything and see a match percentage (50% is the line). Let a friend try to check that other voices are ignored. Commands are not run during a test.
- "Remove my voice" now deletes the whole voice print.
- Voice lock switch and strictness can be changed on the new screen; the lock restarts the ears for you.
- The service stays quiet while the screen is open (the screen shows the phrases instead of speaking them).
- NOTE: written without a compiler. If the GitHub build shows a Kotlin error, the first error line names the file.

VERSION 5.0 (iPhone look, Siri-style voice panel and replies, "Hey <name>")
- Whole app restyled in iOS dark: pure black background, grouped rounded cells, system blue as the only tint, large title, iOS-style tab bar with line icons, iOS switches (green), filled blue / grey tinted buttons that dim when pressed (no Android ripple), iMessage-style blue and grey chat bubbles, Settings-style rounded-square feature icons.
- Voice panel (screen and lock screen) is now a Siri-style glowing wave (blue, purple, pink, cyan blended together) in a dark glass sheet; the typing pill is a black Dynamic-Island-style capsule. Sheet slides in and out with iOS easing.
- Replies are phrased like Siri: answer first, short, calm, no filler like "Sure" or "Of course". Applies to the normal brain, the search brain, the streaming brain and Live chat, in every language.
- Voice: speaking pace set to a calm 1.0, Live chat voice changed to "Aoede" (smoothest built-in Gemini voice). Apple's real Siri voice cannot be installed on Android; the voice picker still starts with the closest-to-Siri Google voices.
- Speed: removed the always-running background glow and 15 endless spinning rings (they redrew the screen all day); removed the row-by-row cascade on every tab change; the wave uses time-based motion, no allocations while drawing, and stops completely when the window is hidden; panel text is only updated when it really changes.
- "Hey <name>" like Hey Siri: Riya now answers only after you say "Hey <your name>" (switch in Settings; turned on once for everyone on this update). Bare "Hey <name>" gets a short reply like "Yes?", "I'm listening.", "Go ahead." or "Mm-hmm?". Right after she speaks you can still answer without saying it again.
- Any name you choose now accepts its likely mis-spellings (rakshi = rakshee, rakshy, raakshi ...), is passed to Google's recogniser as a hint ("hey <name>", "hey <name> hang up"), and works in the offline hearing too.
- "Hey <name>, hang up" ends the call, also as "hangup", "hung up", "end the call", "cut the call", "disconnect", "decline". Works during a call (no spoken reply, one small buzz = done) and when the phone is ringing.
- ONE NAME: the app, its icon label, the Accessibility entry, the Quick Settings tile, notifications and every spoken or on-screen message now say "Nova" ("Hey Nova"). The name lives in one place (AppInfo.kt) and everyone is moved to it once on this update. New icon: a Siri-style glowing orb on black.
- ALWAYS ANSWERS WHEN CALLED: a second or third "Hey Nova" is no longer ignored for 4 seconds (that gap swallowed quick repeats); only the speech engine's own duplicate within about 1 s is dropped. The instant buzz and the voice panel now react every 1.2 s instead of every 2.5 s. Splits like "hey no va" count as a call too.
- Nothing about hearing, commands, unlock or payment guard was touched.

VERSION 4.4 (hears a distant voice more clearly)
- Turned on the phone's own hardware automatic gain control (AGC) on the microphone, where the phone has one.
- Added a software gain boost: when your voice is quiet because you are far from the phone, it is raised back up towards a normal speaking level before it reaches the recognizer, easing in and out over about a second so it never jumps mid-word. True silence is never boosted, and a voice already close and clear is left alone, so it never clips or distorts.
- Settings > Hearing > "Hear from further away" (on by default). Turn it off if it ever reacts to background noise too much; tap START again after changing it.
- This helps when your voice is simply quiet because of distance. It cannot create words that were drowned out entirely by loud background noise, and very far distances with echo or wind will still be harder to catch.

VERSION 4.3 (Quick Settings tile for the payment guard)
- Added a Riya tile for the Quick Settings row (swipe down twice, tap the pencil / edit icon, drag Riya up next to Wi-Fi and Flashlight). It shows ON or OFF at a glance and tapping it jumps straight to the Accessibility screen, collapsing the shade first.
- The payment-opened / payment-closed notifications now mention the tile as the faster route.
- This is still only a shortcut to the real Accessibility switch: Android does not let any app flip another app's permission switch from code — on purpose, since that is exactly what a banking-fraud app would want to be able to do. So the actual off/on step is still one tap on Android's own switch; nothing bypasses or hides Riya from a bank's security check.

VERSION 4.2 (payment app guard notifications)
- Nothing else was touched, as asked. Added only: when a watched payment or banking app (Paytm, PhonePe, Google Pay, BHIM, and the common bank apps) opens, a notification appears; tap it to jump straight to Settings > Accessibility, then switch Riya off there and open the app again. When you leave or close that app, a second notification reminds you to switch Riya back on, same one tap.
- Riya cannot switch her own Accessibility on or off by herself — Android does not allow any app to do that, on purpose, since that is exactly what a banking-fraud app would want to do. This feature only ever points you to the Settings switch; it never bypasses or hides Riya from the bank's own security check.
- Settings > Payment app guard: turn the notifications off, or add another app's package name to watch.

VERSION 4.1 (Google only, less battery)
- OFFLINE BRAIN REMOVED: the on-phone AI model (MediaPipe) and its download / choose / delete screens are gone. Every answer now comes from Google (Gemini, with Google Search for weather, news, scores, prices and on the lock screen). If Gemini is too slow she tries a keyless web answer; with no internet she says so. Gemini now gets 12 s (18 s on a weak signal) before giving up, because there is no on-phone fallback.
- The offline hearing (Vosk) is KEPT on purpose: it is what hears her name, "next", "stop music" and works on the lock screen without opening Google's recogniser. It is not an answering brain.
- BATTERY: the heavy speech recognisers now run only when there is sound. In a quiet room the microphone is read but nothing is recognised (the last 0.3 s is kept so the first word is not lost). Also: 3 guesses instead of 5, bigger audio chunks (fewer wake-ups), the media check runs every 2 s instead of 1.5 s, and the echo canceller is off.
- Every other feature is unchanged.

VERSION 4.0 (reels / music commands and her name work while a video or song is playing)
- WHY IT FAILED: while a reel or song plays, the normal ears hear the video's voices non-stop, so a sentence never "ends" and her name / "next" was never delivered. Also, "Music guard" was switched off whenever "Stay quiet while a video plays" was on (the default), and a bare "next" was thrown away.
- NEW MEDIA EARS: while sound plays, a tiny recogniser listens ONLY for her name and these words: next, previous, skip, swipe up / down, pause, play, stop music, next song, previous song. Everything else (video voices, lyrics, traffic) is ignored, so it works over loud sound.
- REELS / SHORTS: say just "next" = swipe up, "previous" = swipe down (no name needed while Reels / Shorts / Instagram / Facebook / TikTok are in front). Elsewhere say "Riya, next". YouTube Shorts now swipes when there is no next-video button.
- MUSIC: "play next song", "next song", "previous song", "stop music" work with or without her name while music plays.
- HER NAME: say "Riya" while a video / song plays: a tiny buzz confirms she heard it, the sound is lowered for a few seconds, she answers "Haa, tell me", then the volume comes back by itself.
- Echo canceller removed from the microphone (it could cancel your voice while the phone plays loud sound).
- Settings: "Hands-free guard while a video / reel / song plays" (ON) and "plain next / previous work without her name in Reels" (ON).
- Needs Accessibility ON for the swipe.

VERSION 3.9 (lock / unlock check)
- TEST BUTTON BY VOICE: say "Riya, test unlock". She locks the phone, waits, unlocks it with the saved PIN and says "Lock and unlock test passed", or says exactly what failed (no PIN saved, Accessibility off, no number pad found, wrong PIN, phone did not lock ...).
- "UNLOCK" is also understood when the speech engine writes it as "unluck", "unlook", "unlok", "on lock", "in lock" or "open lock".
- "Phone unlocked." is shown on the main screen after a voice unlock.
- Some phones have an OK / Done key instead of Enter on the PIN pad: it is pressed too.
- If the screen turns off but the phone does not really lock for some seconds, that is your phone's "Automatically lock after ..." setting: set it to immediately.

VERSION 3.8 (Gemini Live voice chat, also on the lock screen; safer lock command)
- GEMINI LIVE: a real-time two-way voice conversation with Gemini (your voice goes up, Gemini's natural voice comes back at once). Start it by saying "Riya, live" / "Riya, let's talk" / "Riya, talk to Gemini". Stop it by saying "bye" or "stop live" (she says goodbye first). It also stops by itself after 2 minutes of quiet.
- ON THE LOCK SCREEN: with the new switch "Gemini Live voice chat when the phone is locked" (Settings > Unlock, ON by default), when the phone is locked you say "Riya" and then your question or a normal sentence, and Gemini Live answers by voice. The phone is NOT unlocked for ordinary chat any more; real commands (open an app, call, play...) still unlock it with your saved PIN.
- Needs: internet + Gemini key saved in my settings. The first model name that works for your key is used (gemini-3.8-live, then gemini-3.1-flash-live-preview, then the 2.5 native-audio models); put your own model name in the "live_model" setting if Google renames it.
- While Live is on, Riya's own offline ears are paused (only one thing can use the microphone) and phone commands do not work until you end Live. Gemini Live does not check Voice Match: anyone near the phone could chat with it, but it cannot unlock or control the phone.
- LOCK BY VOICE: "Riya, lock the phone" also understands mis-heard "luck / look / log the phone", and she tells you if the phone could not be locked (Accessibility or Device admin missing).

VERSION 3.7 (she keeps hearing after the screen locks)
- LOCKED / SCREEN OFF: when the phone gave her no microphone she used to try 6 times and then switch to Google speech, which is silent on a locked phone, so she stayed deaf. Now, while the screen is off or locked, she never gives up on the offline ears and keeps reopening the microphone (waiting 0.4 s, 0.8 s ... up to 3 s between tries).
- SILENT MIC DETECTED: some phones keep the mic "open" after locking but feed it pure silence. After 8 seconds of exact silence she now reopens the microphone by herself.
- REELS / SHORTS: "next" and "previous" now also swipe in Facebook Lite, ShareChat, Moj, Josh, Roposo, X and Pinterest (before: Instagram, Facebook, TikTok, Snapchat, YouTube Shorts only).
- For a stubborn phone: Settings > Apps > Riya > Battery > Unrestricted, and allow Autostart / "run in background" (Xiaomi, Oppo, Vivo, Realme, Samsung "never sleeping apps").

VERSION 3.6 (one call = one answer, unlock works for every command)
- ONE CALL, ONE ANSWER: if the same words arrive twice within 1.5 seconds (two engines, a re-sent result) they are handled once. A bare "Riya" gets "Haa, tell me" once; a second one inside 4 seconds is ignored.
- FASTER REPLY AFTER ONLY HER NAME: she waits 0.38 s of silence (before 0.6 s) before she answers "Haa, tell me".
- MORE SPELLINGS OF HER NAME are accepted (raya, rya, riyo, reiya, riaa ...), so a different pronunciation still wakes her.
- UNLOCK FIXED: "Only my voice can unlock" used to refuse EVERY unlock when Voice Match was not trained, even with the PIN saved. Now the voice check is applied only when Voice Match is trained; otherwise the saved PIN is typed. (Safer: train Voice Match in Settings so nobody else can unlock your phone by voice.)
- EVERY COMMAND UNLOCKS THE LOCKED PHONE BY DEFAULT: "Unlock for every command" is now ON (questions like "what is the time" are still answered on the lock screen). Saying just "unlock" unlocks once and no longer repeats "already unlocked".

VERSION 3.5 (she answers EVERY call, never stays deaf)
- CALLING HER WHILE SHE TALKS: before, only the word "stop" could interrupt her, so her name was ignored while she spoke. Now her name (and its 3 commonest spellings) also interrupts at once, with a tiny buzz, and she listens: your next sentence works even without her name for 8 seconds. Ordinary talk and noise still cannot cut her off.
- NEVER DEAF: every 4 seconds she checks that her ears are really running (when nobody is talking). If the offline ears stopped silently, or the Google ears are idle, they are started again. Before, a lost recogniser or a stopped listening thread could leave her deaf until you opened the app.
- Just her name: she says "Haa, tell me" and waits for the command (unchanged).

VERSION 3.4 (she no longer cuts your sentence; misheard words are corrected)
- PAUSES IN THE MIDDLE OF A SENTENCE: she used to decide you were finished after only 0.2 - 0.3 seconds of silence, so "open Paytm ... send 500 ... to Vinod" was cut in pieces and the pieces were lost. Now the wait depends on what you said: 0.2 s after a finished command like "next one", about 0.4 s after her name plus a full command, 0.65 s otherwise, and 1.5 s when the sentence is clearly half said ("open", "call", "send 500", "pay 500 to", "turn on"). If the sentence still got split, the first half is held for 2.3 seconds and joined with the next words. The main screen shows "Waiting for the rest ...".
- MISHEARD / MISSPELT COMMAND WORDS ARE CORRECTED: "cal vinod" = call, "opan / opn instagram" = open, "plae music" = play, "pase" = pause, "serch" = search, "lunch youtube" = launch, "swich off wifi", "turn on bluetoot", "increas volume", "sent / sand 500 to vinod" = send. Only the command words are changed (first word and system words); names, apps and long sentences for Gemini are left alone.
- APP NAMES by sound: if the spelling is far off ("instagrum", "yutube") the app whose name SOUNDS the same is opened, but only when it is clearly the best match.
- AMOUNTS: "two fifty" = 250, "seven fifty" = 750 (before: 52 and 57).
- Tested on a computer: 25 word-fix cases, 25 half-sentence cases, 19 payment sentences (open paytm / phone pay / google pay / bhim, send / sent / pay, rupee sign, "five hundred", "two thousand" ...).

VERSION 3.3 (Telugu / Hindi commands run on the phone)
- "కాల్ టు వెంకటేష్", "వెంకటేష్ కి కాల్ చేయి", "ఇన్‌స్టాగ్రామ్ ఓపెన్ చేయి", "యూట్యూబ్ తెరవండి", "रिया वेंकटेश को कॉल करो", "यूट्यूब खोलो" ... are understood on the phone at once (no internet, no Gemini wait): call / open / play / lock / unlock.
- The assistant's name written in Telugu or Hindi script (రియా, रिया) is now recognised as the wake name. Before, only English letters matched, so a command with the name in Telugu was ignored.
- Names written in Telugu / Hindi script are matched with saved contacts by sound (వెంకటేష్ = Venkatesh), also when the contact itself is saved in Telugu.
- If "Say the name before commands" is ON in Settings, say the name (Riya / రియా) first, or switch it OFF. Other Telugu sentences still go to Gemini.

VERSION 3.2 (she finishes what she is saying; only "stop" cuts her off)
- While she is speaking, ordinary talk, other commands and noise can no longer cut her off. The "stop" listener now accepts only the word "stop" (alone or with her name: "Riya, stop"), so it no longer fires falsely.
- A new reply that comes while she is talking waits and is spoken AFTER the current one (before: it cut the current sentence). Streamed answers keep going sentence by sentence; a new command heard between two sentences no longer drops the rest of the answer.
- After "stop" she is quiet at once and listens again right away; the next command works even without her name for 8 seconds.
- Not changed: an incoming call is still announced at once (it is urgent).

VERSION 3.1 (unlock by voice made reliable)
- "Riya, unlock phone" is understood in more spellings (unlock, un lock, unlocked, "on lock ...") and is checked FIRST, so it can no longer be taken for "phone ..." (a call).
- When she cannot unlock she now SAYS the exact reason (before: always "save your PIN", even when the PIN was saved): no PIN saved | auto-unlock switched off | Accessibility off | Voice Match not trained (default "Only my voice can unlock" is ON: train your voice, or switch it off in Settings > Phone unlock) | not a number PIN | number pad not found | wrong PIN.
- The number pad is found on more phone brands (more key names, "2 ABC" style keys, any lock-screen window), looked for at once instead of after a fixed wait, retried once if a key could not be pressed (never after a wrong PIN), and the voice sheet is closed twice so it cannot cover the pad.
- Unlocking can no longer get stuck "busy" (25 second safety reset), so it works again and again.

VERSION 3.0 (speed: lock screen and everywhere)
- LOCK / UNLOCK / VIDEO / SIGNAL CHANGES NO LONGER MAKE HER DEAF: the offline speech model is now loaded once when Riya starts and shared (it used to be reloaded from storage every time the screen locked, unlocked, a video started or the signal changed - several seconds of not hearing you). Switching ears now takes a fraction of a second.
- FASTER FINISH: when you say her name plus a command she acts about 100 ms sooner, and the ears run at audio priority.
- INSTANT "HEARD YOU": a tiny buzz the moment she hears her name.
- LOCK SCREEN: the voice sheet was being launched again on every partial word; now it is launched once.
- SHORTER WAITS: after unlock (0.12 s instead of 0.4 s), pending command after unlock (0.45 s), offline-ears retry (0.4 s), Google silence limits, offline-voice fallback (1.3 s), slightly faster speaking speed (1.1).

VERSION 2.9 (next one every time, payment commands)
- "Riya, next one" / "next" / "previous" / "pause" / "mute": the command is now understood in many more spellings (next on, next wan, nextone, nest one, next reels, next one.), and the best of the engine's guesses is used, not just the first.
- While a video is playing and talking, the command is also taken from the live words (no need to wait for the sentence to end), and talk that follows it in the same sentence is ignored. This is the likely reason it worked once and then not again.
- The main screen's yellow text now says what she did: "Next: swiped the reel" / "pressed the player button" / "sent the media key" (and tells you if Accessibility is OFF).
- PAYMENTS: "open Google Pay / Phone Pay send ..." (two-word app names) never matched before: fixed. Also understood now: rupee sign, "500 rs", "500/-", "please", "pay team" (Paytm mis-heard). The "yes" step accepts more words, listens to all of the engine's guesses and asks again (twice) instead of cancelling on noise.

VERSION 2.8 (unlock by voice, Maya / name fixes)
- VOICE TRAINING is now 10 short sentences of 3 words each ("Open the camera", "Maya, next one" ...). Train again after updating.
- REELS / SHORTS: next / previous use a stronger swipe, YouTube Shorts is detected better, mute works even on phones that ignore the mute key, and mis-heard words (nest, paws, mood ...) are corrected.
- UNLOCK BY VOICE: Settings > Phone unlock (PIN) > type your phone PIN once > SAVE PIN. The PIN is stored encrypted (Android Keystore) on the phone only; it is NOT in the source code. When the phone is locked and a command needs it open (call, open app, play, WhatsApp, payment, Wi-Fi ...) Riya wakes the screen, swipes up, types the PIN and then does the task. "Riya, unlock" also works. Music commands (next / pause) never need unlocking.
- SAFETY: "Only my voice can unlock" is ON by default and needs Voice Match (Settings > TRAIN MY VOICE, then switch "Only respond to my voice" ON). Switch it off only if you accept that anyone who says the name can unlock the phone.
- PAYMENTS: if the payment app asks to be unlocked (app PIN / passcode / screen lock) Riya types the same PIN, at most twice. She never types the UPI PIN and refuses any screen that mentions UPI, a bank or an amount. She still stops at the UPI PIN screen for you to type it.
- NEEDS: Accessibility ON, number-PIN lock screen (not pattern / fingerprint only). Some phone brands hide the lock-screen keypad from apps; then Riya says she could not unlock and waits for you.
- NAME NOT HEARD (e.g. "Maya, next"): extra spellings (maia, mia, mya, "my a" ...) are accepted; while music plays they are accepted only together with next / previous / pause / play. If she still ignores you, the main screen now shows what she heard (yellow text). YouTube: she presses the player's own "Next video" button when it is on screen, otherwise the media Next key.

VERSION 2.7 (silent calls, Wi-Fi / Bluetooth, quiet while videos play)
- DURING A CALL Riya is completely silent: she never speaks and ignores ordinary talk. She keeps listening with the on-phone ears (Google speech is not used, so the call keeps the microphone) and reacts ONLY when you say her name first:
  "Riya, cut the call" (also: end the call, hang up) | "Riya, speaker on" / "speaker off" | "Riya, video call" (turns on video) | "Riya, turn on Wi-Fi" / "turn off Wi-Fi" | "Riya, turn on Bluetooth" / "turn off Bluetooth".
  Feedback is a small buzz: one buzz = done, two buzzes = could not (the reason is shown on the main screen).
  Works for normal phone calls and for WhatsApp / Meet style calls.
- WI-FI / BLUETOOTH: "Riya, turn on Wi-Fi", "turn off Bluetooth" also work any time (not only in calls). Android does not let apps switch them directly any more, so Riya opens Quick Settings and presses the tile for you (Accessibility must be ON, phone unlocked). Before this, "turn off Bluetooth" could stop Riya herself: fixed.
- QUIET WHILE VIDEO / MOVIE / MUSIC PLAYS: when anything is playing (YouTube, a movie in any app, music) Riya stays muted. Nothing is accepted without her name: no bare next / pause / stop, no music guard, no panel. Say "Riya" and then the command (or "Riya, next"). Turn it off in Features > Music by voice > "Stay quiet while a video / movie / music plays".
- LIMITS you should know: (1) some phones silence the microphone for other apps during a call, then she cannot hear you until the call ends; (2) video during a normal phone call only works if your phone, SIM and network offer video calling, otherwise there is no video button to press; (3) when the call is on speaker, the other person's voice can reach the microphone: turn on Voice Match so only you can give commands; (4) Quick Settings tiles differ per phone brand, so Wi-Fi / Bluetooth may need a small adjustment on some models.

VERSION 2.6 (instant caller name, weak-signal mode, new WhatsApp-style app)
- NEW LOOK: top bar with live status and a network chip, four swipeable screens with a bottom bar like WhatsApp: Riya (live chat bubbles + animated glow), Features (stories row + searchable list of EVERYTHING Riya can do, tap a feature to see how to use it, each shows Ready / Set up), Setup (progress bar + all steps + offline brain), Settings.
- INCOMING CALLS, 0-1 SECOND: contacts are kept in memory, so the name is found instantly. Order: saved name, then likely name (same number saved with another prefix, or the name the call log remembers), then the number digit by digit. The sentence is short ("Vinod is calling") and uses the on-phone voice, which starts immediately even with no signal. The microphone is paused only after the voice has started.
- FASTEST START: Setup > "Instant caller name" (choose Riya as call screening app). Android then gives Riya the number BEFORE the phone rings. Riya never blocks or changes a call. Without it the normal phone broadcast is used (waits at most a quarter of a second for the number).
- WEAK / NO SIGNAL: Riya watches the connection (Android's own report plus the speed of her real requests). When it is weak she automatically (1) hears you with the on-phone Vosk ears instead of Google speech, (2) speaks with the on-phone voice instead of a network voice, (3) answers non-live questions with the on-phone brain at once, and for live questions waits longer on the network. A network voice that has not started within 1.8 seconds is repeated with the on-phone voice. When the signal is good again she switches back by herself. The chip at the top shows Online / Weak / Offline.
- For the best weak-signal result: install the offline brain once (Setup) and keep the offline hearing models in the build.

VERSION 2.5: "Riya, play next song" / "play previous song" (also "next song", "skip song", "previous song", "go back one song") work in any music app and also by the music guard without the name. If music was paused it starts playing; if no music app is open it opens one.

VERSION 2.4 (music by voice + instant answers)
- MUSIC: "Riya, stop music" / "pause music" pauses whatever is playing, in ANY music app (Spotify, JioSaavn, PLAYit, YouTube Music, Gaana, Wynk ...). "Riya, start playing music" resumes it, or opens your music app and starts playing by itself (Spotify first). Name another app any time: "Riya, play music on JioSaavn". Choose your default in the app: Music by voice > CHOOSE MUSIC APP. Small buzz instead of a spoken reply, so your music is not interrupted.
- MUSIC GUARD: while music plays, a tiny word-list ear listens for only "stop music", "pause music", "next song", "previous song". Crowd and traffic talk cannot become any other command. The name is not needed for these.
- ONLY MY VOICE: for the best protection in a crowd, turn on Voice Match (TRAIN MY VOICE once). Then the music guard and every other command accept only your voice. Without Voice Match, anyone who says "stop music" near the phone can stop it. Keep the phone near you, or use earphones with a mic, in very loud places.
- Needs: Accessibility ON (backup for apps that ignore the pause/play keys), Display over other apps, and the phone unlocked to open a music app.
- INSTANT ANSWERS: Gemini now streams its answer and Riya starts speaking the first sentence right away (about one second) instead of waiting for the whole answer. Google first, offline brain only if Google fails.

VERSION 2.3 (Google first, faster, Siri-like voice)
- Every answer is asked from Google Gemini FIRST (with Google Search for live facts and on the lock screen). The offline brain answers only if Gemini fails, times out (9 seconds) or there is no internet. If the offline brain is not installed, a keyless web answer is tried, then a spoken message.
- Faster: Gemini "thinking" switched off, shorter answers, strict time limit, so a slow network never leaves you waiting.
- Voice: Riya now picks a Siri-like voice automatically (natural US English, female, network/neural when available) at a calm speed. Apple's real Siri voice cannot be installed on Android. To change: main screen > Riya's voice > CHOOSE VOICE. The first entry is "Auto: Siri-like", the ones marked with a star are the closest, the rest are below.
- For the best voice: Phone Settings > Languages > Text-to-speech > Google > install "English (United States)" voices and download the high-quality ones.
- Everyone's saved voice is reset once so the new default applies. Pick again if you want another.

VERSION 2.2 (pay by voice)
- "Riya, open PhonePe send Vinod 500" (also Paytm, Google Pay / gpay, BHIM; also "send 500 to Vinod on gpay"). Several contacts with the same name: she reads numbers, you say the number. She then repeats name and amount and waits for "yes". After yes she opens the app, finds the person, types the amount, presses pay and stops at the UPI PIN screen. YOU type the PIN; Riya never reads, hears or stores it. Limit 1,00,000 rupees. Say "stop" to cancel. Needs Accessibility ON.
- Payment apps change their screens often. If she gets stuck, the main screen shows the labels she saw (yellow text); send them to the developer to adjust the steps.

VERSION 2.1 (videos)
- While a video / reel is playing Riya switches to the offline mic, which does not pause the video, and ignores voices coming from the video (they are only commands if you say her name or Voice Match recognises you).
- Reels / Shorts control (needs Accessibility ON): next, previous, pause, play, mute, unmute. First say "Riya, next"; for the next 25 seconds just say "next" / "previous". With Voice Match on, no name is needed at all. These give a small buzz and no spoken answer, so the video is not interrupted.

VERSION 2 CHANGES
- Lock screen / online: questions are answered from the internet (Gemini + Google Search if you have a Gemini key; otherwise weather, Wikipedia and DuckDuckGo with no key). The offline brain is only the fallback.
- Google-style voice panel: four coloured bars that follow your voice, live transcript and answer. Overlay on an unlocked phone, full sheet on the lock screen. While typing it becomes a small pill at the top.
- Type by voice: no spoken messages any more (small buzz only), types exactly at the cursor / the box you last tapped, never jumps to another box.
- Voice Match: fixed lost voice prints, matches against every training sentence, new Strict/Normal/Relaxed setting. Please TRAIN MY VOICE once again after updating.
- New main screen with animated glow and bars.

BUILD THE APK
Upload this folder to GitHub, open the Actions tab, wait for "Build APK", download the Riya-APK artifact.
(Or open in Android Studio > Build > Build APK(s).)

FIRST RUN - tap the buttons in the app in order
1 Allow microphone, contacts, calls & notifications
2 Allow lock screen (Device admin)
3 Allow display over other apps
4 Allow background running (battery)  -> choose Allow
5 Allow Do Not Disturb access for Riya (this lets it mute the listening beep)
6 Enable Accessibility -> Riya -> On (only used to press Send in WhatsApp)
   (Android 13+: if it is greyed out, Settings > Apps > Riya > 3-dot menu > Allow restricted settings)
7 (Offline chat) In the app, 'Offline voice chat' card: tap DOWNLOAD (about 1.6 GB, Wi-Fi) once, or CHOOSE FILE if you already have the model file
8 Type the name (e.g. Janu) and tap START

COMMANDS (start with the name you set in the app, default Riya)
open <ANY app name>  (e.g. open Instagram, open Settings, open PhonePe)
lock screen | open camera
play <song> | play <song> on YouTube
call <name>   (if several match, Riya reads them numbered - just say the number, e.g. "three", no name needed)
send WhatsApp to <name> saying <message>
flashlight on / off
volume up / down / max / mute / 50
what's the time | what's the date
stop


NEW IN THIS VERSION
- Colourful screen with a live orb: Listening / Thinking / Speaking, plus what it heard and replied.
- Setup list shows a green tick for every step already done.
- Faster: one reused speech recogniser, instant restart, picks a contact the moment you say the number.
- Talks with you: after Riya speaks you can answer WITHOUT the name for 8 seconds.
- Small talk works offline (hello, how are you, jokes, battery, thanks, bye).
- Optional AI brain: paste an Anthropic API key in the app and Riya answers any question out loud.

OFFLINE VOICE CHAT
- Hearing: Vosk speech recognition, bundled in the APK (the GitHub build downloads the two speech models).
- Answers: Qwen2.5-1.5B running on the phone (MediaPipe). Say any question; no name needed (wake-word switch is OFF by default).
- Phone commands (open app, call, WhatsApp, flashlight...) still work the same way.

WORKS WITHOUT INTERNET: open apps, call, WhatsApp compose, flashlight, volume, time/date/battery, camera, lock screen,
close all apps, home/back/recents/notifications/screenshot, alarm and timer, wifi/bluetooth settings, local music, and chat (offline brain).
NEEDS INTERNET: YouTube/Spotify, sending the WhatsApp message itself, weather/news-type questions.

BRAINS: live questions (weather/news/score/price) use the online AI key when internet is on; everything else uses the on-phone brain, which also works offline.

SPEED: answers start speaking sentence-by-sentence while the model is still thinking; speech end is detected after about half a second. For the quickest answers use the FAST BRAIN (0.5B) button.

INCOMING CALLS: Riya reads out the caller's contact name, or the number digit by digit if it is not saved (works offline). Say 'answer' or 'reject'. Allow the Phone permissions when asked.

VOICE MATCH (only your voice)
- In the app, 'Voice Match' card: tap TRAIN MY VOICE and read the 5 sentences Riya says (quiet room, normal voice).
- After that Riya ignores other voices. If she rejects you, the screen shows the match score; train again in a quiet place. REMOVE deletes your voice.
- The GitHub build downloads the speaker model (vosk-model-spk-0.4) automatically.

TYPE BY VOICE
- Put the cursor in any text box (WhatsApp, mail, notes ...) and say: Riya, start typing. Then speak; Riya types your words with capitals, punctuation and spelling fixes.
- Say: send | new line | delete that | clear text | stop typing. Spoken punctuation works: comma, full stop, question mark.
- One sentence only: Riya, type I will be late today.
- Chats: 'open WhatsApp Ramu' or 'open WhatsApp Business Ramu' opens the chat; then speak your message and say 'send'.
- Needs Accessibility switched ON. For best accuracy use Google hearing (offline hearing OFF) and a Gemini key for smart auto-correct.

WHATSAPP CALLS
- 'Riya, open WhatsApp Business Ramu call'  -> normal WhatsApp voice call.
- 'Riya, open WhatsApp Ramu video call' / 'video call Ramu' / 'call Ramu on WhatsApp' -> video or voice call in WhatsApp or WhatsApp Business.
- Works best for contacts that are on WhatsApp (they have a call shortcut). Otherwise Riya opens the chat and taps the call button (needs Accessibility ON).

SEVERAL PEOPLE WITH THE SAME NAME
- 'Riya, open WhatsApp Rama video call' with contacts Rama, Ramya Krishna and Rama Reddy: Riya reads them numbered ('1, Rama. 2, Ramya Krishna. 3, Rama Reddy. Say the number to start the video call'). Say 'two' (or the name) and she does it. Say 'cancel' to stop.
- Names that sound alike (Rama / Ramya / Ramu) are all offered. Works for phone calls, WhatsApp / WhatsApp Business chats, voice calls, video calls and messages.
