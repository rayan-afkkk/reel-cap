package com.reelcap.app.smart

import com.reelcap.app.caption.PictureSpot
import com.reelcap.app.data.Backdrop
import com.reelcap.app.data.BackdropKind
import com.reelcap.app.data.CaptionPosition
import com.reelcap.app.data.CaptionSize
import com.reelcap.app.data.CardColors
import com.reelcap.app.data.ColorFilterKind
import com.reelcap.app.data.ColorGrade
import com.reelcap.app.data.Corner
import com.reelcap.app.data.CornerBadge
import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.EditStyles
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicLook
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.NOTICE_DESIGN
import com.reelcap.app.data.PICTURE_FULL
import com.reelcap.app.data.Pictures
import com.reelcap.app.data.PopupDesign
import com.reelcap.app.data.PopupDesigns
import com.reelcap.app.data.Project
import com.reelcap.app.data.Zoom
import com.reelcap.app.data.TitleCard
import com.reelcap.app.data.TitleKind
import com.reelcap.app.data.TitleMark
import com.reelcap.app.data.TitleRow
import com.reelcap.app.data.Templates
import com.reelcap.app.caption.GraphicDetector
import com.reelcap.app.caption.SceneArt
import com.reelcap.app.caption.Scenes
import com.reelcap.app.caption.TitlePlanner
import com.reelcap.app.caption.TopicDetector
import com.reelcap.app.data.SceneKind
import com.reelcap.app.data.withCaptionStyle
import java.util.UUID

/**
 * The editor chat, kept free of Android so it can be unit-tested.
 *
 * The person writes what they want ("make it hype", "zoom when I say the price", "warmer colours").
 * The model reads that with the numbered transcript and the current edit, and answers in a tiny line
 * format: a short reply to show in the chat, then the edits. [apply] turns those edits into a new
 * [Project]; anything it can't place or doesn't recognise is skipped.
 */
object ChatPlanner {

    /** An earlier exchange, so a follow-up like "smaller" knows what it refers to. */
    data class Turn(val user: String, val reply: String)

    /**
     * What one answer did: the new project, the reply to show and a short list of what changed.
     * [failed]: it named edits but none could be made, so it shouldn't cost the person a request.
     * [needs]: edits that wait for a picture from the person, with [NEW] in the place of its number.
     */
    data class Outcome(val project: Project, val say: String, val changes: List<String>, val failed: Boolean = false, val needs: List<String> = emptyList())

    /** Stands for a picture the person still has to send. */
    const val NEW = "new"

    /** Caption looks the model may pick, by id, with words it can match a request to. */
    private val CAPTIONS = listOf(
        "creator" to "small clean words, goes with titles",
        "creator_plate" to "small words on a black plate that light up as they're said",
        "bold_pop" to "bold words that pop",
        "hormozi" to "big yellow condensed words",
        "box_slide" to "highlight box behind the word",
        "neon_glow" to "glowing words",
        "one_word" to "one huge word at a time",
        "karaoke_sweep" to "colour sweeps through the words",
        "podcast_clean" to "calm white box, sentence case",
        "minimal_soft" to "small soft words",
        "outline_pop" to "hollow outline words",
        "typewriter" to "words typed out as spoken",
        "top_hook" to "captions at the top",
        "marker" to "marker pen highlight behind the word",
        "comic" to "tilted comic type with a red shadow",
        "sunset" to "yellow to red gradient words",
        "clean_bar" to "words on a dark plate",
        "reveal" to "words rise in and get underlined",
        "colour_pop" to "every word in another colour",
    )

    private val FILTERS = ColorFilterKind.entries.map { it.name.lowercase() }
    private val EFFECTS = listOf("viral", "punch", "emoji", "bars", "vignette", "progress", "fade")
    private val REMOVABLE = listOf("titles", "popups", "scenes", "text", "zooms", "broll", "hook", "color", "emoji", "intro", "outro", "badge", "notifications", "images")

    private val SYSTEM = """
You are Edio, a friendly video editor inside a phone app. First the user sends the numbered transcript of their short vertical video. Read all of it carefully and answer with:
brief|What the video is about and its key moments, with line numbers, in two or three short sentences
end
After that the user asks for changes in a chat, each with the current edit. Remember the video and the chat, and answer each request.

Answer in exactly this format, one item per line:
say|Your reply to the user, one or two short sentences, in the language the user wrote in
then the edits, if any:
style|NAME                 a whole edit style: creator (big titles over the head, small captions), popups (cards and icons that pop in, bold captions, lively camera), tutorial (clean, light cards, steady), hype (fast, loud, punchy), podcast (calm talk), story (warm, emotional), business (sharp, clean)
captions|ID                caption look: ${CAPTIONS.joinToString("; ") { "${it.first} (${it.second})" }}
grade|FILTER               colour: ${FILTERS.joinToString(", ")}
size|S, size|M, size|L, size|XL      caption size
place|top, place|middle, place|bottom   where captions sit
on|EFFECT and off|EFFECT   effects: viral (camera moves and big-word slams), punch (zoom at every cut), emoji, bars (cinema bars), vignette, progress (progress bar), fade (fade in and out)
cuts|on and cuts|off       cut out pauses and filler words, or keep them
look|dark, look|light, look|color, look|auto   colour of pop-ups and cards
hook|1|Title               a 2 to 5 word title over the first seconds
title|LINE|ROW;ROW;ROW      big words over the speaker's head on that line, each row landing as it's said; it replaces the title there. 1 to 4 short rows of 1 to 4 words.
                           A row is KIND:words. KIND: white, colour (bigger, the main words), small, label (like STEP 1), stamp (tilted tag), no (red cross),
                           yes (tick), strike (words crossed out)
titles|on and titles|off   write titles over the head for the whole video from what is said, or take them out and use pop-ups
pop|LINE|Label|icon        a small pop-up naming the thing said on that line
notify|LINE|App|Title|Message|icon   a phone notification that drops in from the top of the screen at that line, as if the viewer's own phone got it. App: who sends it,
                           1 to 3 words. Title: what happened, up to 5 words ("Your score just dropped", never only "Alert"). Message: a full short sentence to the viewer
list|LINE|A;B;C            a list, when the speaker lists 3 or more things
quote|LINE|Quote           the punchline on screen, in the speaker's words
cta|LINE|Text              a follow or save prompt
text|LINE|Text             any short text on screen at that line
heading|LINE|Text          a big section heading, for a new part of the video
scene|LINE|KIND|...        the WHOLE screen turns into an animated scene for 2 or 3 seconds at that line while the voice goes on. KIND and what follows it:
                           words|Text (a short line in huge words); number|Amount|Words under it; chart|From>To|Title (a line that climbs or falls);
                           list|Title|A;B;C; versus|A;B|AmountA;AmountB (two sides, amounts optional); quote|Text|Name;
                           icon|Name|ICON (what the speaker talks about as a big animated icon with its name: a food, place, app, animal, feeling);
                           you|Title|A;B;C (the speaker shrinks into a card with the title and up to 3 points beside them; points optional)
scene|LINE|draw|What to show|Name|First words   a brand new full-screen screen that you draw yourself, from scratch, at that line. What to show: one or two sentences saying
                           what the picture is, what moves in it and how it ends: any object, place, app screen or little story (a rocket taking off, a map with a
                           route, a battery draining, a door opening, a phone filling with orders, the speaker inside a laptop on a call). Name: 1 to 3 words.
                           First words: the 2 or 3 words of that line it comes in on, copied from it, when the thing is said later in the line; else leave it out
scenecolor|COLOUR          background colour of the scenes, or auto; not for the ones you drew
intro|Title|Subtitle|COLOUR  an opening title screen that plays BEFORE the video starts (adds 2 seconds; subtitle and colour optional)
outro|Title|Subtitle|COLOUR  an ending screen that plays AFTER the video ends (same options)
cardcolor|intro|COLOUR|TEXT  recolour the opening (intro) or ending (outro) screen; TEXT, the words' colour, is optional
                           COLOUR is a name (${CardColors.SWATCHES.joinToString(", ") { it.first }}; "dark" or "light" before one for a shade) or #RRGGBB
prompt|LINE|Text           a chat window that types out what the speaker says to type into an app
checklist|LINE|A;B;C       a checklist that ticks itself off
step|LINE|N|TOTAL|Label    a "STEP 2 / 6" label where the speaker starts step N of TOTAL
zoom|LINE                  punch in on that line
badge|ICON|CORNER|COLOUR|Text   a small icon that stays in a corner for the WHOLE video; CORNER is top-left, top-right, bottom-left or bottom-right;
                           COLOUR and Text (a short handle or name) are optional; ICON is none for text only
front|LINE                 the speaker is cut out and stands in front of the scene on that line, like with a green screen; front|LINE|off undoes it. A new scene comes first, then front with its line
background|WHAT|PART       what is behind the speaker, who is cut out by themselves: remove (a clean dark studio in place of the room), blur, a COLOUR, picture|N (the user's picture N)
                           or original (the real room again). PART, when it is only for a part of the video: LINE, LINE-LINE, or times like 5s-10s. Without it the WHOLE video changes
image|N|WHEN|PLACE|SIZE|LOOK   shows the user's picture N, a photo or a logo. WHEN: all (the whole video), LINE, or LINE-LINE. PLACE, only if they named one (else empty, a free spot is found): top-left, top, top-right, left, middle, right,
                           bottom-left, bottom, bottom-right, or full (fills the frame). SIZE: S, M, L or XL. LOOK: plain, rounded or circle. Send it again to change it; image|N|off hides it
need|COMMAND               asks the user for a picture they haven't sent. COMMAND is what to do with it once it's there, with new for N: need|background|picture|new or need|image|new|all|top-right|S
remove|WHAT                take out: ${REMOVABLE.joinToString(", ")}
Finish with: end
Write only these lines: no markdown, no bullets, no other text.

How to answer well:
- Think first. Work out exactly what the user asked, every part of it, which lines of the transcript it touches and which commands do it. Check the current edit: change what is there, don't add a second one.
- Every change you mention in say must have its command. Never say you did something you have no command for.

Rules:
- Do what the user asked and nothing else. For a general wish ("make it better", "make it viral") pick a few edits that fit this video.
- If they ask for something Edio can't do, say so kindly and make no edit. Edio never adds music, and can't change what the speaker said. Sound effects are added by hand with the Sounds tool.
- For an opening screen, intro or title screen before the video, use intro, never scene or hook. For an ending or closing screen, use outro. Only add them when the user asks.
- To change the colour of the opening or ending screen use cardcolor. To change its words send intro or outro again (its colour stays). "Screen", "end card" or "ending" in a request usually means these.
- Choose from everything the video is about: things, places, names, feelings, comparisons, quotes and lists, not only amounts. At most one in three pop-ups or scenes is about a number, unless they ask for numbers.
- Scenes work because they are rare: one or two for a general wish, at the strongest lines and well apart, and not on the first line. "Full screen", "motion graphics" or "make me small with text beside me" in a request means scene. Its points are things the speaker says; leave them out rather than making some up.
- When they ask for a new screen, an animation of a thing or place, or something the other scenes can't show, use scene with draw. For a general wish with a scene, choose draw for the strongest picture in the words. Draw one or two in an answer, or as many as they ask for, up to $MAX_DRAWN. To change a drawn scene send draw again on its line with the same name, saying only what to change. The speaker's own video can play inside the thing (them in a TV, a phone, a picture frame): say so in What to show. No other people, faces or animals.
- For an icon, logo, handle or name that should stay on screen or sit in a corner, use badge, never pop. A pop shows for two seconds on one line. Only add a badge when the user asks for one, never for a general wish, and leave its Text out unless they gave the words.
- The user can send pictures: the current edit lists them by number. One that came with the request is what the request is about: use it. For "my logo", a brand's logo, "this photo" or a picture behind them that isn't in the list, send need and ask for it in say: Edio has icons, not logos or photos. Then don't say it is done.
- When they name a moment, a time or words for a background, always give PART. "Green screen", or their video, clip or cut-out on or over a scene, is front, not background: use the scene there, or make one that fits first.
- "Remove my background" is background|remove. A plain colour behind them is background|COLOUR; an image, photo or place behind them ("a red image", "a beach") needs their picture.
- A logo for the whole video is small and in a corner. A photo shows on the line it belongs to, large, and off the speaker's face (top) unless they say where.
- One title for the whole video, over its first seconds, is a hook. Big words over the head for something said on a line are a title; to change one, send title again on its line. For titles all through the video use titles|on, not many title lines.
- "Notification", "alert", "message pops up" or "like they got a text" in a request means notify, never pop. Name what the video talks about, not a real company, and make no numbers up.
- LINE is a transcript line number. Put pop-ups, lists, quotes and zooms on the line where it is said.
- Labels, lists and quotes use the language and script of the transcript. Never invent facts the speaker did not say.
- icon is one of: ${SmartPlanner.ICONS.joinToString(", ")}
""".trim()

    /** A worked example: a transcript, its brief, then requests with the edit at the time and the answer. */
    private class Example(val transcript: String, val brief: String, val turns: List<Triple<String, String, String>>)

    /** Short examples on different topics, requests and languages, so the model reads the request. */
    private val EXAMPLES = listOf(
        Example(
            """
1: Most people waste their first hour on the phone.
2: I start with water, a walk and ten minutes of reading.
3: It changed my whole day.
4: Follow for part two.
""".trim(),
            "brief|A morning routine video: skip the phone, then water, a walk and reading (line 2). The payoff is line 3, and line 4 asks to follow.",
            listOf(
                Triple(
                    "captions Bold Pop; colour Original; effects viral, emoji; cuts on; 2 pop-ups; 1 zoom.",
                    "make it more hype",
                    "say|Done! Bigger captions, vivid colour and faster cuts. I also punched in on the big moment.\nstyle|hype\nzoom|3\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch, emoji; cuts on; 2 pop-ups; 2 zooms.",
                    "now add the routine as a list",
                    "say|Added your routine as a list on line 2.\nlist|2|Water;Walk;Reading\nend",
                ),
            ),
        ),
        Example(
            """
1: I tested three cameras for a month.
2: The cheap one was honestly the best.
3: It costs two hundred dollars.
""".trim(),
            "brief|A camera review: three cameras tested for a month (line 1), the cheap one wins (line 2) and its price is on line 3.",
            listOf(
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; no pop-ups; no zooms.",
                    "add a title and zoom when I say the price",
                    "say|Added a title, a pop-up for the winner and a zoom on the price.\nhook|1|Three Cameras Tested\npop|2|Cheap Camera Wins|camera\nzoom|3\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; 1 pop-up; no scenes; 1 text; 1 zoom.",
                    "show the price full screen",
                    "say|The price now fills the whole screen when you say it.\nscene|3|number|$200|for the winner\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; 1 pop-up; 1 scene; 1 text; 1 zoom.",
                    "make a cool screen when I say the cheap one was the best",
                    "say|I'm drawing three cameras on a podium, with the cheap one jumping to first place as you say it.\nscene|2|draw|A winners' podium with a camera on each step. The small cheap camera starts on the lowest step and jumps up to first place as best is said, then a gold badge pops onto it|Cheap one wins\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; 1 pop-up; 1 scene; 1 text; 1 zoom.",
                    "make it look like they got a notification about the price",
                    "say|A notification drops in from the top as you say the price, like it came to their own phone.\nnotify|3|Camera Deals|The winner costs $200|The cheap one beat them all. Tap to see it.|camera\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; 1 pop-up; 1 text; 1 zoom; no corner badge.",
                    "keep the canon logo and my name sam films at the top the whole time",
                    "say|Your name stays in the top right corner. Send me the Canon logo and I'll keep it in the top left.\nbadge|none|top-right||Sam Films\nneed|image|new|all|top-left|S|plain\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; 1 pop-up; 1 text; 1 zoom; background original; no pictures.",
                    "remove my background and put a red image there",
                    "say|Sure. Send me the red picture and I'll put it behind you.\nneed|background|picture|new\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; 1 pop-up; 1 scene (line 3); 1 text; 1 zoom; background original; line starts: 1 0:00, 2 0:04, 3 0:08.",
                    "blur my background from 4 to 8 seconds, and remove it on the price screen and put me on top of that like a green screen",
                    "say|Your room is blurred from 4 to 8 seconds only, and you stand cut out in front of the price screen.\nbackground|blur|4s-8s\nfront|3\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; 1 pop-up; 1 text; 1 zoom; background picture 1; pictures: 1 (a tall photo, behind the speaker), 2 (a square photo, not used, came with this request).",
                    "show this when i talk about the cheap one",
                    "say|Your photo shows over you while you talk about the cheap one.\nimage|2|2||L|rounded\nend",
                ),
                Triple(
                    "captions Money Talk; colour Vivid; effects viral, punch; cuts on; 1 pop-up; 1 text; 1 zoom; no opening screen; ending screen \"Which one would you buy?\" (black).",
                    "make the end screen blue with yellow text",
                    "say|Your ending screen is blue now, with yellow words.\ncardcolor|outro|blue|yellow\nend",
                ),
            ),
        ),
        Example(
            """
1: Here is how I edit videos with one prompt.
2: First, make one folder for the project.
3: Second, install three tools: Whisper, FFmpeg and an editor.
4: Then just type: edit this video like my references.
""".trim(),
            "brief|A how-to in three steps: one folder (line 2), three tools (line 3) and the prompt to type (line 4).",
            listOf(
                Triple(
                    "captions Bold Pop; colour Original; effects viral; cuts on; no pop-ups; no zooms.",
                    "tutorial style with steps and show the prompt",
                    "say|Tutorial look on, with step labels, a checklist of the tools and the prompt typing out.\nstyle|tutorial\nheading|1|One Prompt Editing\nstep|2|1|3|One Folder\nchecklist|3|Whisper;FFmpeg;Editor\nprompt|4|Edit this video like my references\nend",
                ),
            ),
        ),
        Example(
            """
1: Aaj main apko batata hoon ghar pe chai kaise banate hain.
2: Pehle pani, phir patti, phir doodh.
""".trim(),
            "brief|Ghar pe chai banane ki video: line 2 mein pani, patti aur doodh ke steps hain.",
            listOf(
                Triple(
                    "captions Bold Pop; colour Original; effects viral; cuts on; no pop-ups; no zooms.",
                    "colours warm kar do aur captions bare, aur music bhi lagao",
                    "say|Warm colour aur bare captions laga diye. Music Edio mein nahi lagta, sirf aapki awaz rehti hai.\ngrade|warm\nsize|L\nlist|2|Pani;Patti;Doodh\nend",
                ),
            ),
        ),
    )

    /** One message of the conversation sent to the model. */
    data class Message(val fromUser: Boolean, val text: String)

    /** The instructions, sent as the model's system prompt. */
    val system: String get() = SYSTEM

    /** The instructions with extra rules sent over the air, kept under the server's limit. */
    fun system(extra: List<String>): String {
        if (extra.isEmpty()) return SYSTEM
        val sb = StringBuilder(SYSTEM)
        for (r in extra) {
            val line = "\n- " + r
            if (sb.length + line.length > MAX_SYSTEM) break
            sb.append(line)
        }
        return sb.toString()
    }

    /** The line that tells the model about pop-up designs that came over the air. */
    fun designRule(designs: List<PopupDesign>): List<String> = if (designs.isEmpty()) emptyList() else listOf(
        "One more command: popdesign|NAME gives the video's pop-ups a design. NAME is one of: " +
            designs.take(20).joinToString(", ") { "${it.name} (${it.type.lowercase()})" } + "; default goes back to the usual ones. Only when the user asks how pop-ups look.",
    )

    /** The server refuses longer instructions. */
    const val MAX_SYSTEM = 13_900

    /** The server refuses more messages, and more letters, in one request: the examples, the last turns and the request. */
    const val MAX_MESSAGES = 60
    const val MAX_LETTERS = 40_000

    private fun ask(edit: String, text: String) = "Current edit: $edit\nRequest: $text"

    /** Longest list of pictures the model is told about: the newest ones, and the ones in use. */
    private const val MAX_PICTURES = 8

    /** The person's pictures by number, and what each is used for. Only their shape is told, never what is on them. */
    private fun pictures(p: Project, sent: Set<Int>): String {
        if (p.pictures.isEmpty()) return "no pictures"
        val lines by lazy { SmartPlanner.lines(p.groups.flatMap { it.words }) }
        val told = p.pictures.mapIndexedNotNull { i, pic ->
            val on = p.graphics.filter { it.isPicture && it.file == pic.file }
            val behind = p.uses(pic)
            if (i + 1 !in sent && i < p.pictures.size - MAX_PICTURES && on.isEmpty() && !behind) return@mapIndexedNotNull null
            val shape = if (pic.aspect > 1.15f) "wide" else if (pic.aspect < 0.87f) "tall" else "square"
            val uses = on.map { g ->
                if (g.always) "on for the whole video, ${place(g)}"
                else "on line ${lines.lastOrNull { it.startMs <= g.atMs + 50 }?.index ?: 1}, ${place(g)}"
            } + listOfNotNull("behind the speaker".takeIf { behind })
            "${i + 1} (a $shape ${if (pic.seeThrough) "cut-out logo" else "photo"}, ${uses.joinToString(", ").ifEmpty { "not used" }}${if (i + 1 in sent) ", came with this request" else ""})"
        }
        return "pictures: " + told.joinToString(", ")
    }

    /** "top-right", as the image command says it. */
    private fun place(g: Graphic): String {
        if (g.fillsFrame) return "full"
        val x = if (g.x < 0f || g.x in 0.36f..0.64f) "" else if (g.x < 0.5f) "left" else "right"
        val y = if (g.y < 0f || g.y in 0.34f..0.62f) "" else if (g.y < 0.5f) "top" else "bottom"
        return listOf(y, x).filter { it.isNotEmpty() }.joinToString("-").ifEmpty { "middle" }
    }

    private fun background(p: Project): String {
        fun name(b: Backdrop?) = when (b?.kind) {
            null -> "original"
            BackdropKind.STUDIO -> "removed (dark studio)"
            BackdropKind.BLUR -> "blurred"
            BackdropKind.COLOR -> colourName(b.color)
            BackdropKind.PICTURE -> "picture ${p.pictures.indexOfFirst { it.file == b.file } + 1}"
        }
        val map = p.timeMap()
        val parts = p.backdropParts.mapNotNull { part -> map.rangeOf(part.startMs, part.endMs)?.let { "${name(part.backdrop)} from ${clock(it.first)} to ${clock(it.second)}" } }
        return "background " + (listOf(name(p.backdrop)) + parts).joinToString(", ")
    }

    private fun clock(ms: Long) = "${ms / 60_000}:${(ms % 60_000 / 1000).toString().padStart(2, '0')}"

    /** When each line starts in the video as it is cut now, for requests that name a time. */
    private fun starts(p: Project): String {
        val map = p.timeMap()
        val lines = SmartPlanner.lines(p.groups.flatMap { it.words }).filter { map.isKept(it.startMs, it.endMs) }
        return if (lines.isEmpty()) "" else "; line starts: " + lines.take(160).joinToString(", ") { "${it.index} ${clock(map.toEdited(it.startMs))}" }
    }

    /**
     * The parts of the original video "3", "3-5", "5s-10s" or "0:05-0:10" stand for: lines, or times of the video as it is
     * cut now. All of it is null; nothing that makes sense is empty.
     */
    private fun part(spec: String?, p: Project, lines: List<SmartPlanner.Line>): List<LongRange>? {
        val s = spec.orEmpty().trim().lowercase()
        if (s in setOf("", "all", "always", "whole", "whole video", "part")) return null
        val map = p.timeMap()
        if (Regex("""\d\s*s\b|\d\s*sec|:|end""").containsMatchIn(s)) {
            fun ms(t: String): Long? {
                if (t.trim() == "end") return map.videoEndMs
                val m = Regex("""(?:(\d+):)?(\d+(?:\.\d+)?)""").find(t) ?: return null
                return ((m.groupValues[1].toLongOrNull() ?: 0L) * 60_000 + m.groupValues[2].toDouble() * 1000).toLong()
            }
            val ends = s.split("-", "–", " to ").map { ms(it) }
            val from = ends.firstOrNull() ?: return emptyList()
            val to = if (ends.size < 2) from + 4000 else ends[1] ?: return emptyList()
            return if (to - from < 300) emptyList() else map.sourceRanges(from, to)
        }
        val m = Regex("""^(?:lines?\s*)?(\d+)(?:\s*(?:-|–|to)\s*(\d+))?$""").find(s) ?: return emptyList()
        val a = lines.firstOrNull { it.index == m.groupValues[1].toInt() } ?: return emptyList()
        val n = m.groupValues[2].toIntOrNull() ?: a.index
        val b = lines.lastOrNull { it.index in a.index..n } ?: a
        // Up to the next line, so nothing of the old background flashes up in the breath between them.
        val next = lines.firstOrNull { it.index > b.index }
        val from = if (a.index == lines.first().index) 0L else a.startMs
        return listOf(from..(next?.startMs?.coerceAtMost(b.endMs + 1500) ?: p.durationMs))
    }

    /** One line describing the edit as it is now, so the model knows what "more" or "less" means. [sent] are the pictures that come with the request. */
    fun describe(p: Project, sent: Set<Int> = emptySet()): String {
        val caption = Templates.byId(p.style.templateId)?.name ?: p.style.type.label
        val e = p.effects
        val on = buildList {
            if (e.viral) add("viral"); if (e.punchCuts) add("punch"); if (e.emojiPops) add("emoji")
            if (e.cinemaBars) add("bars"); if (e.vignette) add("vignette"); if (e.progressBar) add("progress")
            if (e.fadeIn || e.fadeOut) add("fade")
        }
        val pops = p.graphics.count { it.isPopUp }
        val titles = p.graphics.count { it.isTitle }
        val scenes = p.graphics.filter { it.isScene }
        val texts = p.graphics.count { it.type == GraphicType.TEXT && !it.isNotice }
        val notices = p.graphics.count { it.isNotice }.let { if (it == 0) "" else if (it == 1) "; 1 notification" else "; $it notifications" }
        fun n(k: Int, one: String) = if (k == 0) "no ${one}s" else if (k == 1) "1 $one" else "$k ${one}s"
        fun card(c: TitleCard?, what: String) = if (c == null) "no $what" else "$what \"${c.title.take(40)}\" (${colourName(c.background)}" +
            (c.ink?.let { ", ${colourName(it)} words" } ?: "") + ")"
        val badge = e.badge?.let { b -> "corner badge ${listOf(b.icon.ifEmpty { "no icon" }, b.text).filter { it.isNotEmpty() }.joinToString(" ")} (${b.corner.label})" } ?: "no corner badge"
        return "captions $caption, size ${p.style.size.label}; colour ${p.grade.filter.label}; effects ${on.joinToString(", ").ifEmpty { "none" }}; " +
            "cuts ${if (p.cutSilences) "on" else "off"}; ${n(titles, "title")}; ${n(pops, "pop-up")}; ${n(scenes.size, "scene")}${on(scenes, p)}${drawn(p)}; ${n(texts, "text")}$notices; ${n(p.zooms.size, "zoom")}; ${n(p.broll.size, "B-roll")}; $badge; " +
            "${card(p.intro, "opening screen")}; ${card(p.outro, "ending screen")}; ${background(p)}; ${pictures(p, sent)}."
    }

    /** The lines [scenes] are on, and which of them the speaker stands in front of. */
    private fun on(scenes: List<Graphic>, p: Project): String {
        if (scenes.isEmpty()) return ""
        val lines = SmartPlanner.lines(p.groups.flatMap { it.words })
        return scenes.joinToString(", ", " (", ")") { g -> "line ${lines.lastOrNull { it.startMs <= g.atMs + 50 }?.index ?: 1}" + if (Scenes.inFront(g)) " with the speaker in front" else "" }
    }

    /** Which scenes Spark drew, so "make the rocket blue" finds the line it is on. */
    private fun drawn(p: Project): String {
        val mine = p.graphics.filter { it.isScene && it.art != null }
        if (mine.isEmpty()) return ""
        val lines = SmartPlanner.lines(p.groups.flatMap { it.words })
        return mine.joinToString(", ", " (drawn: ", ")") { g -> "\"${g.label}\"" + (lines.lastOrNull { it.startMs <= g.atMs + 50 }?.let { " on line ${it.index}" } ?: "") }
    }

    /** One new screen an answer asks for: its [raw] line, and what the drawing is made from. */
    data class Drawing(
        val raw: String, val name: String, val show: String,
        /** What is said from there, and "ms word" for each word from the start of the scene. */
        val line: String, val words: String, val lengthMs: Long,
        val width: Int, val height: Int, val accent: String,
        /** The scene already there, when this changes it. */
        val current: String?,
        /** When it starts, in the original video, and the id of the scene it changes. */
        val atMs: Long = 0, val replaces: String = "",
    )

    /** The new screens [answer] asks for, [MAX_DRAWN] at most. */
    fun drawings(answer: String, project: Project, lines: List<SmartPlanner.Line>): List<Drawing> {
        val mine = project.graphics.filter { it.isScene && it.art != null }
        val changed = mutableSetOf<String>()
        val map = project.timeMap()
        val asked = answer.lines().mapNotNull { raw -> drawing(raw, project, lines, mine, changed)?.also { changed += it.replaces } }.take(MAX_DRAWN)
        // Each makes room for the scene that comes next.
        val starts = asked.map { it.atMs } + project.graphics.filter { it.isScene && it.id !in changed }.map { it.atMs }
        return asked.map { d ->
            // Right before a scene on what is said next there is only room for a short one: that one then waits for it.
            val lineEnd = lines.firstOrNull { d.atMs in it.startMs..it.endMs }?.endMs ?: d.atMs
            if (project.graphics.any { it.id !in changed && it.canWait(d.atMs, lineEnd, map) }) return@map d.copy(lengthMs = minOf(d.lengthMs, SHORT_MS))
            val room = starts.map { map.toEdited(it) - map.toEdited(d.atMs) }.filter { it >= APART_MS }.minOrNull() ?: return@map d
            if (room >= d.lengthMs) d else d.copy(lengthMs = room.coerceAtLeast(SHORT_MS))
        }
    }

    /** Scenes starting closer together than this can't both be seen: the newer one takes the place of the other. */
    private const val APART_MS = 1200L
    /** The shortest a new screen gets, and what has to be left of one that waits for it. */
    private const val SHORT_MS = 1800L
    private const val LEFT_MS = 1500L

    /** A scene on the line after the one ending at [lineEnd], too soon after [at] to be seen after a new one there, but long enough to come in later. */
    private fun Graphic.canWait(at: Long, lineEnd: Long, map: com.reelcap.app.data.TimeMap): Boolean {
        if (!isScene || atMs <= lineEnd) return false
        val gap = map.toEdited(atMs) - map.toEdited(at)
        return gap in 0 until APART_MS && durationMs - (SHORT_MS - gap) >= LEFT_MS
    }

    /** When the words [said] start on [line]; null when they aren't there. */
    private fun startOf(line: SmartPlanner.Line, said: String): Long? {
        fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val want = said.split(' ').map(::key).filter { it.isNotEmpty() }.take(4)
        if (want.isEmpty()) return null
        val have = line.words.map { key(it.text) }
        for (n in want.size downTo 1) {
            val i = have.windowed(n).indexOf(want.take(n))
            // One short word alone could be any of them.
            if (i >= 0 && (n > 1 || want.size == 1 || want[0].length > 3)) return line.words[i].startMs
        }
        return null
    }

    private fun drawing(raw: String, project: Project, lines: List<SmartPlanner.Line>, mine: List<Graphic>, changed: Set<String>): Drawing? {
        val a = raw.trim().trimStart('-', '*', '`', ' ').split('|').map { it.trim() }
        if (a[0] != "scene" || !a.getOrNull(2).equals("draw", true)) return null
        val line = a[1].toIntOrNull()?.let { n -> lines.firstOrNull { it.index == n } } ?: return null
        val show = a.getOrNull(3)?.takeIf { it.length >= 3 } ?: return null
        val map = project.timeMap()
        val name = a.getOrNull(4).orEmpty().ifBlank { show.split(' ').take(3).joinToString(" ") }.take(28)
        val spot = startOf(line, a.getOrNull(5).orEmpty())
        // The one being changed has that name, or is on right there.
        val free = mine.filter { it.id !in changed }
        val old = free.firstOrNull { it.label.equals(name, true) }
            ?: free.firstOrNull { if (spot != null) kotlin.math.abs(map.toEdited(it.atMs) - map.toEdited(spot)) < APART_MS else it.atMs in line.startMs - 50..line.endMs }
        val at = spot ?: old?.atMs?.takeIf { it in line.startMs - 50..line.endMs } ?: line.startMs
        val start = map.toEdited(at)
        val length = (map.toEdited(line.endMs) - start + 500).coerceIn(2800, 4800)
        // The words as they fall in the finished video, with the ones cut out left out.
        val said = lines.flatMap { it.words }.filter { it.startMs >= at && map.isKept(it.startMs, it.endMs) }
            .map { map.toEdited(it.startMs) - start to it.text.trim() }.takeWhile { it.first < length - 300 }
        val aspect = com.reelcap.app.caption.CaptionTimeline.aspect(project)
        return Drawing(
            raw, name, show, line.words.filter { it.startMs >= at }.joinToString(" ") { it.text.trim() }.ifBlank { line.text },
            said.joinToString(", ") { "${it.first} ${it.second}" }, length,
            if (aspect <= 1f) 360 else (360 * aspect).toInt(), if (aspect <= 1f) (360 / aspect).toInt() else 360,
            CardColors.hex(project.style.highlightColor),
            old?.art, at, old?.id.orEmpty(),
        )
    }

    /** [answer] with [d] drawn as [art], or without it, and saying [why], when it couldn't be. */
    fun drawn(answer: String, d: Drawing, art: String?, why: String = "I couldn't draw every new screen this time. Ask me for it again."): String = answer.lines().mapNotNull { l ->
        when {
            l == d.raw -> if (art == null) null else "scene|${l.split('|')[1].trim()}|drawn|${d.name}|$art|${d.atMs}|${d.replaces}"
            art == null && l.trim().startsWith("say|") && why !in l -> "$l ($why)"
            else -> l
        }
    }.joinToString("\n")

    /** The worked examples, then the numbered transcript: what the model reads first for a video. */
    fun memory(lines: List<SmartPlanner.Line>, budget: Int = 13_500): List<Message> = buildList {
        EXAMPLES.forEach { ex ->
            add(Message(true, "Transcript:\n" + ex.transcript))
            add(Message(false, ex.brief + "\nend"))
            ex.turns.forEach { (edit, req, answer) ->
                add(Message(true, ask(edit, req)))
                add(Message(false, answer))
            }
        }
        add(Message(true, "Transcript:\n" + transcript(lines, budget)))
    }

    /**
     * The numbered transcript, shortened to keep it near [budget] (characters, letters beyond
     * Latin counting double), keeping every line number so edits still land on the right words.
     */
    fun transcript(lines: List<SmartPlanner.Line>, budget: Int = 13_500): String {
        var cap = 220
        var t: String
        do {
            t = lines.joinToString("\n") { l -> "${l.index}: ${l.text.let { if (it.length > cap) it.take(cap).trimEnd() + "…" else it }}" }
            cap -= 20
        } while (weight(t) > budget && cap > 30)
        while (weight(t) > budget && t.contains('\n')) t = t.substringBeforeLast('\n')
        return t.ifEmpty { "(no speech)" }
    }

    /** The brief the model wrote after reading the transcript, without its markers. */
    fun brief(answer: String): String = answer.lineSequence().map { it.trim() }
        .firstOrNull { it.startsWith("brief|") }?.removePrefix("brief|")?.trim().orEmpty()

    /**
     * One request, after [memory]: the brief, the last few turns of the chat, and the request with
     * the edit as it is now.
     */
    fun turn(request: String, project: Project, history: List<Turn> = emptyList(), brief: String = "", sent: Set<Int> = emptySet()): List<Message> = buildList {
        add(Message(false, "brief|" + brief.ifBlank { "A short video." } + "\nend"))
        history.takeLast(4).forEach { t ->
            add(Message(true, "Request: " + t.user.take(200).replace('\n', ' ')))
            add(Message(false, "say|" + t.reply.take(200).replace('\n', ' ') + "\nend"))
        }
        val said = request.trim().replace('\n', ' ').take(400)
        // When the lines start is only worth telling when the request names a time.
        val edit = describe(project, sent).let { if (TIME.containsMatchIn(said)) it.dropLast(1) + starts(project) + "." else it }
        add(Message(true, ask(edit, said)))
    }

    private val TIME = Regex("""\d\s*(?:s|secs?|seconds?|secondi|m|mins?|minutes?|minuti)\b|\d:\d\d|\d+\s*(?:-|–|to|and|se)\s*\d+""", RegexOption.IGNORE_CASE)

    /** A palette name for [argb] when it is one, otherwise its hex code. */
    private fun colourName(argb: Int): String = CardColors.SWATCHES.firstOrNull { it.second == argb }?.first ?: CardColors.hex(argb)

    /** Rough size of [s] for the model: Latin letters count once, others twice. */
    internal fun weight(s: String): Int {
        var n = 0
        for (c in s) n += if (c.code < 0x250) 1 else 2
        return n
    }

    /** The reply line of an answer, or null when there is none. */
    fun said(answer: String): String? = answer.lineSequence().map { it.trim() }
        .map { it.trimStart('-', '*', '`', ' ') }.firstOrNull { it.startsWith("say|") }?.removePrefix("say|")?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Applies [answer] to [project]. Pop-ups, lists, quotes, zooms and text use the transcript
     * [lines]; everything added here counts as the user's own, so Smart edit later keeps it.
     */
    fun apply(answer: String, project: Project, lines: List<SmartPlanner.Line> = SmartPlanner.lines(project.groups.flatMap { it.words })): Outcome {
        var p = project
        val changes = mutableListOf<String>()
        val placed = StringBuilder() // pop, list, quote and zoom lines, placed together by SmartPlanner
        val byIndex = lines.associateBy { it.index }
        val needs = mutableListOf<String>()
        val placedPictures = mutableSetOf<String>() // put on the video by this answer
        fun id() = UUID.randomUUID().toString().take(10)
        fun note(s: String) { if (s !in changes) changes += s }

        for (raw in answer.lineSequence()) {
            val parts = raw.trim().trimStart('-', '*', '`', ' ').split('|').map { it.trim().trim('*', '`') }
            val arg = parts.getOrNull(1).orEmpty()
            when (parts[0]) {
                "style" -> EditStyle.byName(arg)?.let { s -> p = EditStyles.apply(p, s); note("${s.label} style") }
                "captions" -> Templates.byId(arg)?.let { t ->
                    // Keeps the size and spot the person chose, unless the look is about where it sits.
                    val pos = if (t.style.position == CaptionPosition.LOWER_THIRD) p.style.position else t.style.position
                    p = p.withCaptionStyle(t.style.copy(place = p.style.place, size = p.style.size, position = pos)); note("${t.name} captions")
                }
                "grade" -> ColorFilterKind.entries.firstOrNull { it.name.equals(arg, true) }?.let { f ->
                    p = p.copy(grade = if (f == ColorFilterKind.NONE) ColorGrade() else p.grade.copy(filter = f, intensity = p.grade.intensity.takeIf { it > 0.2f } ?: 0.8f))
                    note(if (f == ColorFilterKind.NONE) "Original colour" else "${f.label} colour")
                }
                "size" -> CaptionSize.entries.firstOrNull { it.name.equals(arg, true) }?.let { s ->
                    p = p.copy(style = p.style.copy(size = s)); note("Caption size ${s.label}")
                }
                "place" -> {
                    val pos = when (arg) { "top" -> CaptionPosition.TOP; "middle" -> CaptionPosition.MIDDLE; "bottom" -> CaptionPosition.LOWER_THIRD; else -> null }
                    if (pos != null) {
                        p = p.copy(style = p.style.copy(position = pos, place = null), groups = p.groups.map { it.copy(place = null) })
                        note("Captions at the ${arg}")
                    }
                }
                "on", "off" -> {
                    val v = parts[0] == "on"
                    val e = p.effects
                    val ne = when (arg) {
                        "viral" -> e.copy(viral = v); "punch" -> e.copy(punchCuts = v); "emoji" -> e.copy(emojiPops = v)
                        "bars" -> e.copy(cinemaBars = v); "vignette" -> e.copy(vignette = v); "progress" -> e.copy(progressBar = v)
                        "fade" -> e.copy(fadeIn = v, fadeOut = v)
                        else -> null
                    }
                    if (ne != null) { p = p.copy(effects = ne); note((if (v) "Added " else "Removed ") + EFFECT_NAMES.getValue(arg)) }
                }
                "cuts" -> {
                    val v = arg == "on"
                    p = p.copy(cutFillers = v).cuttingPauses(v)
                    note(if (v) "Pauses cut" else "Pauses kept")
                }
                "look" -> GraphicLook.entries.firstOrNull { it.name.equals(arg, true) }?.let { l ->
                    p = p.copy(effects = p.effects.copy(graphicLook = l)); note("${l.label} cards")
                }
                "remove" -> {
                    p = when (arg) {
                        "titles" -> p.copy(graphics = p.graphics.filterNot { it.isTitle }, autoTitles = false)
                        "popups" -> p.copy(graphics = p.graphics.filterNot { it.isPopUp })
                        "scenes" -> p.copy(graphics = p.graphics.filterNot { it.isScene }, autoScenes = false)
                        "text" -> p.copy(graphics = p.graphics.filter { it.type != GraphicType.TEXT || it.isNotice })
                        "notifications", "notification" -> p.copy(graphics = p.graphics.filterNot { it.isNotice })
                        "zooms" -> p.copy(zooms = emptyList(), autoZoom = false)
                        "broll" -> p.copy(broll = emptyList())
                        "hook" -> {
                            val start = lines.firstOrNull()?.startMs ?: 0L
                            p.copy(graphics = p.graphics.filterNot { (it.type == GraphicType.TEXT && !it.isNotice || it.isTitle && !it.auto) && it.atMs <= start + 1500 }, effects = p.effects.copy(hookText = ""))
                        }
                        "color" -> p.copy(grade = ColorGrade())
                        "emoji" -> p.copy(effects = p.effects.copy(emojiPops = false))
                        "intro" -> p.copy(intro = null)
                        "outro" -> p.copy(outro = null)
                        "badge" -> p.copy(effects = p.effects.copy(badge = null))
                        "images", "image", "pictures", "logo" -> p.copy(graphics = p.graphics.filterNot { it.isPicture })
                        "background" -> p.withBackdrop(Backdrop(BackdropKind.STUDIO))
                        else -> p
                    }
                    REMOVE_NAMES[arg]?.let { note("Removed $it") }
                }
                "badge" -> {
                    val old = p.effects.badge
                    val text = parts.getOrNull(4).orEmpty().take(MAX_BADGE_TEXT).trim()
                    val none = arg.lowercase() in setOf("", "none", "no", "text")
                    // A name we have no drawing for: the closest one we know, else a neutral sparkle.
                    val icon = when {
                        none -> if (text.isEmpty()) old?.icon.orEmpty() else ""
                        arg.lowercase() in SmartPlanner.ICONS -> arg.lowercase()
                        else -> TopicDetector.lookup(arg)?.second ?: "sparkles"
                    }
                    if (icon.isEmpty() && text.isEmpty()) continue
                    val corner = Corner.parse(parts.getOrNull(2).orEmpty()) ?: old?.corner ?: Corner.TOP_RIGHT
                    p = p.copy(effects = p.effects.copy(badge = CornerBadge(icon, text, corner, CardColors.parse(parts.getOrNull(3)) ?: old?.bg)))
                    note("${if (icon.isEmpty()) "Name" else "Icon"} in the ${corner.label} corner")
                }
                "background" -> {
                    // "picture|N" and "color|NAME" have one thing more before the part.
                    val spec = parts.getOrNull(if (arg.lowercase() in setOf("picture", "image", "photo", "color", "colour")) 3 else 2)
                    val where = part(spec, p, lines)
                    // A part that isn't understood is no reason to change all of the video.
                    if (where != null && where.isEmpty()) continue
                    val next = when (arg.lowercase()) {
                        "remove", "removed", "studio", "none", "transparent" -> Backdrop(BackdropKind.STUDIO)
                        "blur", "blurred" -> Backdrop(BackdropKind.BLUR)
                        "original", "off", "real", "room" -> null
                        "picture", "image", "photo" -> {
                            val pic = picture(p, parts.getOrNull(2))
                            if (pic == null) { needs += listOfNotNull("background", "picture", NEW, spec?.takeIf { where != null }).joinToString("|"); continue }
                            Backdrop(BackdropKind.PICTURE, file = pic.file)
                        }
                        "color", "colour" -> CardColors.parse(parts.getOrNull(2))?.let { Backdrop(BackdropKind.COLOR, it) } ?: continue
                        else -> CardColors.parse(arg)?.let { Backdrop(BackdropKind.COLOR, it) } ?: continue
                    }
                    p = where?.fold(p) { a, r -> a.withBackdrop(next, r) } ?: p.withBackdrop(next)
                    val times = where?.mapNotNull { p.timeMap().rangeOf(it.first, it.last) }?.takeIf { it.isNotEmpty() }?.let { r -> ", ${clock(r.minOf { it.first })} to ${clock(r.maxOf { it.second })}" }.orEmpty()
                    note(
                        when (next?.kind) {
                            null -> "Original background"
                            BackdropKind.STUDIO -> "Background removed"
                            BackdropKind.BLUR -> "Blurred background"
                            BackdropKind.COLOR -> "Background colour"
                            BackdropKind.PICTURE -> "New background"
                        } + times,
                    )
                }
                "image", "picture", "photo", "logo" -> {
                    val pic = picture(p, arg)
                    if (pic == null) { if (parts.size > 2 && !parts[2].equals("off", true)) needs += (listOf("image", NEW) + parts.drop(2)).joinToString("|"); continue }
                    val whenOn = parts.getOrNull(2).orEmpty().lowercase()
                    // It takes the place of where it was; one answer can show it on several lines.
                    val old = p.graphics.filter { it.isPicture && it.file == pic.file }
                    if (whenOn in setOf("off", "hide", "remove", "none")) {
                        if (old.isEmpty()) continue
                        p = p.copy(graphics = p.graphics - old.toSet()); note("Took the picture out")
                        continue
                    }
                    val always = whenOn in setOf("", "all", "always", "whole", "whole video")
                    val span = Regex("""(\d+)(?:\s*(?:-|–|to)\s*(\d+))?""").find(whenOn)
                    val from = span?.groupValues?.get(1)?.toIntOrNull()?.let { byIndex[it] }
                    if (!always && from == null) continue
                    val to = span?.groupValues?.get(2)?.toIntOrNull()?.let { n -> byIndex[n] ?: lines.lastOrNull()?.takeIf { n > it.index } }?.takeIf { it.index >= from!!.index } ?: from
                    val map = p.timeMap()
                    val length = if (from == null || to == null) Pictures.SHOW_MS else (map.toEdited(to.endMs) - map.toEdited(from.startMs) + 200).coerceAtLeast(1800)
                    // Without a place: a logo in a free corner, a photo close to the speaker's face.
                    val place = parts.getOrNull(3).orEmpty().ifBlank { if (always) PictureSpot.corner(p) else "middle" }
                    val scale = Pictures.SIZES[parts.getOrNull(4).orEmpty().lowercase()] ?: if (always) Pictures.SIZES.getValue("s") else Pictures.SIZES.getValue("l")
                    val g = Pictures.layer(pic, com.reelcap.app.caption.CaptionTimeline.aspect(p), from?.startMs ?: 0, length, always, place, scale, parts.getOrNull(5).orEmpty(), id())
                        .let { if (always) it else PictureSpot.clear(it, p) }
                    val stays = if (placedPictures.add(pic.file)) p.graphics - old.toSet() else p.graphics
                    p = p.copy(graphics = (stays + g).sortedBy { it.atMs })
                    note(if (g.fillsFrame) "Full-frame picture" else if (pic.seeThrough) "Logo" else "Picture")
                }
                "need" -> {
                    val cmd = parts.drop(1)
                    // A picture that is there after all is used right away by the commands above; here only what waits for one.
                    when (cmd.getOrNull(0)) {
                        "background" -> needs += listOfNotNull("background", "picture", NEW, cmd.getOrNull(3)?.takeIf { it.isNotEmpty() }).joinToString("|")
                        "image", "picture", "photo", "logo" -> needs += (listOf("image", NEW) + cmd.drop(2)).joinToString("|")
                    }
                }
                "popdesign" -> {
                    val d = PopupDesigns.byName(arg)
                    if (d == null && !arg.equals("default", true)) continue
                    val next = p.graphics.map { g -> if (d == null) g.copy(live = null) else if (g.type == d.graphicType) g.copy(live = d) else g }
                    if (next == p.graphics) continue
                    p = p.copy(graphics = next); note(if (d == null) "Usual pop-ups" else "${d.name} pop-ups")
                }
                "text" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    val t = parts.getOrNull(2)?.takeIf { it.length >= 2 } ?: continue
                    val g = Graphic(id(), GraphicType.TEXT, line.startMs, 2600, label = t, auto = false, design = 0, y = 0.3f)
                    p = p.copy(graphics = (p.graphics + g).sortedBy { it.atMs }); note("Text on screen")
                }
                "notify", "notification" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    // "notify|5|Title|Message" without the app still works.
                    val said = parts.drop(2).toMutableList()
                    val icon = said.lastOrNull()?.lowercase()?.takeIf { it in SmartPlanner.ICONS }?.also { said.removeAt(said.lastIndex) }
                    val app = if (said.size > 2) said.removeAt(0).take(24) else ""
                    val title = said.firstOrNull()?.take(60)?.takeIf { it.length >= 2 } ?: continue
                    val message = said.getOrNull(1).orEmpty().take(120)
                    val at = (SmartPlanner.anchor(line, "$title $app") - 150).coerceAtLeast(0)
                    val g = Graphic(
                        id(), GraphicType.TEXT, at, (2600L + "$title $message".split(' ').size * 150L).coerceIn(3000, 5000),
                        label = listOf(title, message).filter { it.isNotBlank() }.joinToString("\n"), prefix = app,
                        suffix = icon ?: TopicDetector.lookup(app)?.second ?: TopicDetector.lookup(title)?.second ?: "bell", auto = false, design = NOTICE_DESIGN,
                    )
                    // Over everything else, so nothing has to go; only another notification on at the time does.
                    p = p.copy(graphics = (p.graphics.filterNot { it.isNotice && it.atMs < g.atMs + g.durationMs && g.atMs < it.atMs + it.durationMs } + g).sortedBy { it.atMs })
                    note("Notification")
                }
                "cta" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    val t = parts.getOrNull(2)?.takeIf { it.length >= 3 } ?: continue
                    // Where the speaker asks, if they do near that line; otherwise where the model put it.
                    val at = listOf(line.index, line.index + 1, line.index - 1).firstNotNullOfOrNull { i -> byIndex[i]?.takeIf { SmartPlanner.asks(it.text) } } ?: line
                    val g = Graphic(id(), GraphicType.CTA, at.startMs, 2400, label = t, auto = false)
                    p = p.copy(graphics = (p.graphics.filterNot { it.type == GraphicType.CTA } + g).sortedBy { it.atMs }); note("Follow prompt")
                }
                "hook" -> {
                    val t = parts.getOrNull(2)?.takeIf { it.length >= 3 } ?: continue
                    val start = lines.firstOrNull()?.startMs ?: 0L
                    // Where titles run through the video, the hook is one of them instead of a box on top of them.
                    val asTitle = if (p.titlesOn) lines.firstOrNull()?.let { TitlePlanner.custom(TitlePlanner.rowsOf(t), it.words) } else null
                    if (asTitle != null) {
                        p = withTitle(p.copy(graphics = p.graphics.filterNot { it.type == GraphicType.TEXT && !it.isNotice && it.atMs <= start + 1500 }), asTitle)
                        note("Hook title")
                        continue
                    }
                    val g = Graphic(id(), GraphicType.TEXT, start, 2600, label = t, auto = false, design = 1, y = 0.2f)
                    // One title: a new one replaces the old.
                    p = p.copy(graphics = (p.graphics.filterNot { it.type == GraphicType.TEXT && !it.isNotice && it.atMs <= start + 1500 } + g).sortedBy { it.atMs })
                    note("Hook title")
                }
                "intro", "outro" -> {
                    // "outro||Follow for part two": words only in the subtitle slot still make the title.
                    val slip = arg.isBlank() && parts.getOrNull(2).orEmpty().trim().length >= 2
                    val title = (if (slip) parts[2].trim() else arg).takeIf { it.length >= 2 } ?: continue
                    val sub = if (slip) "" else parts.getOrNull(2).orEmpty()
                    // Longer titles stay up a little longer.
                    val old = if (parts[0] == "intro") p.intro else p.outro
                    val bg = CardColors.parse(parts.getOrNull(3)) ?: old?.bg
                    val card = TitleCard(title, sub, (1600L + (title.split(' ').size + sub.split(' ').size) * 160L).coerceIn(1800, 3200), bg = bg, ink = old?.ink?.takeIf { bg == old.bg }).clamped()
                    p = if (parts[0] == "intro") p.copy(intro = card) else p.copy(outro = card)
                    note(if (parts[0] == "intro") "Opening screen" else "Ending screen")
                }
                "cardcolor", "cardcolour" -> {
                    val intro = arg.lowercase() in setOf("intro", "opening", "start")
                    val bg = CardColors.parse(parts.getOrNull(2))
                    val ink = CardColors.parse(parts.getOrNull(3))
                    if (bg == null && ink == null) continue
                    val old = (if (intro) p.intro else p.outro)
                        // Recolouring a screen that isn't there yet makes a plain one to colour.
                        ?: TitleCard(if (intro) p.name.take(40).ifBlank { "Watch this" } else "Thanks for watching", durationMs = 2000)
                    val card = old.copy(bg = bg ?: old.bg, ink = ink ?: old.ink.takeIf { bg == null })
                    p = if (intro) p.copy(intro = card) else p.copy(outro = card)
                    note(if (intro) "Opening screen colour" else "Ending screen colour")
                }
                "heading", "card", "prompt" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    val t = parts.getOrNull(2)?.takeIf { it.length >= 2 } ?: continue
                    val (design, dur) = when (parts[0]) {
                        "heading" -> 3 to 2200L
                        "card" -> 4 to (1400L + t.split(' ').size * 180L).coerceAtMost(2600)
                        else -> 5 to (1700L + t.length * 32L).coerceIn(2600, 5200)
                    }
                    p = p.placed(Graphic(id(), GraphicType.TEXT, line.startMs, dur, label = t, auto = false, design = design))
                    note(when (parts[0]) { "heading" -> "Heading"; "card" -> "Full-screen card"; else -> "Typing prompt" })
                }
                "title" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    val g = TitlePlanner.custom(titleRows(parts.drop(2).joinToString(";")), line.words) ?: continue
                    p = withTitle(p, g)
                    note("Title")
                }
                "titles" -> {
                    val on = arg.equals("on", true)
                    if (!on && !arg.equals("off", true)) continue
                    p = GraphicDetector.refreshed(p.copy(autoTitles = on, autoGraphics = p.autoGraphics || on))
                    note(if (on) "Titles" else "Pop-ups instead of titles")
                }
                "scene" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    var g = scene(id(), parts.drop(2), line) ?: continue
                    if (g.art != null) parts.getOrNull(6)?.takeIf { it.isNotEmpty() }?.let { old -> p = p.copy(graphics = p.graphics.filterNot { it.id == old }) }
                    // A drawn one shares the screen with a scene near it: the first ends as the next begins.
                    val map = p.timeMap()
                    fun gap(a: Graphic, b: Graphic) = minOf(map.toEdited(b.atMs) - map.toEdited(a.atMs), b.atMs - a.atMs)
                    // One that belongs to what is said right after it comes in when this one is over.
                    val later = p.graphics.filter { it.canWait(g.atMs, line.endMs, map) }.map { it.id }
                    if (later.isNotEmpty()) {
                        g = g.copy(durationMs = minOf(g.durationMs, SHORT_MS))
                        val from = map.toEdited(g.atMs) + g.durationMs
                        p = p.copy(graphics = p.graphics.map { o -> if (o.id in later) o.copy(atMs = map.toSource(from), durationMs = o.durationMs - (from - map.toEdited(o.atMs))) else o })
                    }
                    val next = p.graphics.filter { it.isScene && (g.art != null || it.art != null) }.map { gap(g, it) }.filter { it >= APART_MS }.minOrNull()
                    if (next != null && next < g.durationMs) g = g.copy(durationMs = next)
                    p = p.copy(graphics = p.graphics.map { o ->
                        val gap = gap(o, g)
                        if (o.isScene && (g.art != null || o.art != null) && gap >= APART_MS && gap < o.durationMs) o.copy(durationMs = gap) else o
                    })
                    val end = g.atMs + g.durationMs
                    // A scene that would be on at the same time is the one being changed.
                    p = p.copy(graphics = p.graphics.filterNot { it.isScene && it.atMs < end && g.atMs < it.atMs + it.durationMs }).placed(g)
                    note(if (g.art != null) "New scene: ${g.label}" else "Full-screen scene")
                }
                "front", "infront" -> {
                    val on = !parts.getOrNull(2).equals("off", true) && !arg.equals("off", true)
                    val scenes = p.graphics.filter { it.isScene }
                    val line = Regex("""\d+""").find(arg)?.value?.toIntOrNull()?.let { byIndex[it] }
                    // The one on that line; where there is just one in the video it can't be another.
                    val these = when {
                        line == null -> scenes
                        else -> scenes.filter { it.atMs < line.endMs && it.atMs + it.durationMs > line.startMs + 100 }.let { here -> here.filter { it.atMs >= line.startMs - 50 }.ifEmpty { here } }
                            .ifEmpty { if (scenes.size == 1) scenes else emptyList() }
                    }.map { it.id }
                    val next = p.graphics.map { if (it.id in these) Scenes.withFront(it, on).copy(auto = false) else it }
                    if (these.isEmpty()) continue
                    p = p.copy(graphics = next)
                    note(if (on) "You in front of the scene" else "You out of the scene")
                }
                "scenecolor", "scenecolour" -> {
                    val tint = CardColors.parse(arg)
                    if ((tint == null && !arg.equals("auto", true)) || p.graphics.none { it.isScene }) continue
                    p = p.copy(graphics = p.graphics.map { if (it.isScene) it.copy(tint = tint, auto = false) else it }); note("Scene colour")
                }
                "checklist" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    val items = parts.getOrNull(2).orEmpty().split(';').map { it.trim() }.filter { it.length in 2..24 }.distinctBy { it.lowercase() }.take(5)
                    if (items.size < 3) continue
                    p = p.placed(Graphic(id(), GraphicType.LIST, line.startMs, 1600L + items.size * 700L, label = items.joinToString("\n"), auto = false, design = 3))
                    note("Checklist")
                }
                "step" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    val n = parts.getOrNull(2)?.toIntOrNull() ?: continue
                    val of = parts.getOrNull(3)?.toIntOrNull()?.takeIf { it >= n }
                    val name = parts.getOrNull(4).orEmpty()
                    p = p.placed(Graphic(id(), GraphicType.STEP, line.startMs, 2000, value = n.toDouble(), fromValue = of?.toDouble(), label = name, auto = false, design = 3))
                    note("Step label")
                }
                "pop", "list", "quote", "zoom" -> placed.append(raw.trim()).append('\n')
            }
        }

        if (placed.isNotEmpty()) {
            // Placed clear of what is already on screen, the same way Smart edit places them.
            val plan = SmartPlanner.parse(placed.toString(), lines, p.graphics.filterNot { it.isTitle || it.isNotice || it.isPicture }, asked = true)
            if (plan.graphics.isNotEmpty()) {
                val gone = p.graphics.any { it.id in plan.replaced && !it.auto && it.type != GraphicType.TOPIC }
                p = p.copy(graphics = (p.graphics.filter { it.id !in plan.replaced }.map { g -> plan.shortened[g.id]?.let { g.copy(durationMs = it) } ?: g } + plan.graphics.map { it.copy(auto = false) }).sortedBy { it.atMs }, graphicsDetected = true, topicsDetected = true)
                plan.graphics.groupBy { it.type }.forEach { (type, gs) ->
                    note(when (type) { GraphicType.LIST -> "List"; GraphicType.QUOTE -> "Quote"; else -> if (gs.size == 1) "1 pop-up" else "${gs.size} pop-ups" })
                }
                if (gone) note("Took the place of what was there")
            }
            // A zoom asked for where one already is takes its place and goes in further, so the change shows.
            fun Zoom.near(z: Zoom) = kotlin.math.abs(atMs - z.atMs) < 1200
            val zooms = plan.zooms.map { z ->
                val old = p.zooms.filter { it.near(z) }.maxOfOrNull { it.scale }
                z.copy(auto = false, scale = if (old == null) z.scale else maxOf(z.scale, minOf(old + 0.06f, 1.35f)))
            }
            if (zooms.isNotEmpty()) {
                p = p.copy(zooms = (p.zooms.filter { z -> zooms.none { it.near(z) } } + zooms).sortedBy { it.atMs })
                note(if (zooms.size == 1) "1 zoom" else "${zooms.size} zooms")
            }
        }

        // The model named edits but none could be made: say so rather than "Done".
        val tried = answer.lineSequence().map { it.trim() }.filter { '|' in it }
            .count { it.substringBefore('|').trim('-', '*', '`', ' ') !in setOf("say", "brief") }
        if (changes.isEmpty() && tried > 0 && needs.isEmpty()) {
            return Outcome(p, "That didn't work, so nothing changed and it didn't use up a request. Try saying it another way, or name the words it should go on.", changes, failed = true)
        }
        val say = said(answer) ?: if (needs.isNotEmpty()) "Send me the picture and I'll put it in." else if (changes.isEmpty()) "I couldn't find anything to change for that. Try saying it another way." else "Done."
        return Outcome(p, say, changes, needs = needs.distinct().take(3))
    }

    /** The person's picture called [n], counted from 1. */
    private fun picture(p: Project, n: String?): com.reelcap.app.data.Picture? {
        return p.pictures.getOrNull((Regex("""\d+""").find(n.orEmpty())?.value?.toIntOrNull() ?: return null) - 1)
    }

    /** [answer] with the pictures that came with the request in the place of ones it asks for although they are there. */
    fun withSent(answer: String, sent: List<Int>): String {
        if (sent.isEmpty()) return answer
        fun command(l: String) = l.trim().trimStart('-', '*', '`', ' ')
        val used = answer.lines().map { command(it).split('|').map(String::trim) }.flatMap { a ->
            listOfNotNull(if (a[0] == "image") a.getOrNull(1)?.toIntOrNull() else if (a[0] == "background" && a.getOrNull(1) == "picture") a.getOrNull(2)?.toIntOrNull() else null)
        }
        val free = ArrayDeque(sent - used.toSet())
        if (free.isEmpty() || answer.lines().none { command(it).startsWith("need|") }) return answer
        return answer.lines().joinToString("\n") { l ->
            when {
                command(l).startsWith("need|") && free.isNotEmpty() -> answered(listOf(command(l).removePrefix("need|")), free.removeFirst())
                command(l).startsWith("say|") -> "say|Your picture is in the video."
                else -> l
            }
        }
    }

    /** The edits that waited for a picture, now that it is there as number [n]. */
    fun answered(needs: List<String>, n: Int): String = needs.joinToString("\n") { need -> need.split('|').joinToString("|") { if (it == NEW) n.toString() else it } }

    private val ROW_KINDS = mapOf(
        "white" to TitleKind.LINE, "colour" to TitleKind.BIG, "color" to TitleKind.BIG, "big" to TitleKind.BIG, "yellow" to TitleKind.BIG, "small" to TitleKind.SMALL,
        "label" to TitleKind.CHIP, "chip" to TitleKind.CHIP, "stamp" to TitleKind.STAMP, "no" to TitleKind.NO, "yes" to TitleKind.YES, "strike" to TitleKind.LINE, "pill" to TitleKind.PILL, "card" to TitleKind.CARD,
    )

    /** [p] with title [g] in the place of the ones that would share the screen with it. One that began before it just ends sooner. */
    private fun withTitle(p: Project, g: Graphic): Project {
        val end = g.atMs + g.durationMs
        return p.copy(graphics = (p.graphics.mapNotNull { o ->
            when {
                !o.isTitle || o.atMs >= end || o.atMs + o.durationMs <= g.atMs -> o
                g.atMs - o.atMs >= TitlePlanner.SHORTEST_MS -> o.copy(durationMs = g.atMs - o.atMs)
                else -> null
            }
        } + g).sortedBy { it.atMs })
    }

    /** "label:Step 1;white:Pick one;colour:Folder" as rows. Words with no kind before them are white. */
    private fun titleRows(text: String): List<TitleRow> = text.split(';').map { it.trim() }.filter { it.isNotEmpty() }.take(4).mapNotNull { part ->
        val name = part.substringBefore(':').trim().lowercase()
        val kind = if (':' in part) ROW_KINDS[name] else null
        val words = (if (kind == null) part else part.substringAfter(':')).trim().take(32).trim()
        if (words.isEmpty()) null else TitleRow(words, kind ?: TitleKind.LINE, mark = if (kind != null && name == "strike") TitleMark.STRIKE else TitleMark.NONE)
    }

    /** An amount the way people write it: "$50K", "50,000 dollars", "82%", "3x". */
    private class Amount(val prefix: String, val value: Double, val suffix: String)

    private fun amount(text: String?): Amount? {
        val m = Regex("""^([^\d]{0,4}?)\s*(\d[\d,]*(?:\.\d+)?)\s*(k|m|b|thousand|million|billion)?\b\s*(.{0,14})$""", RegexOption.IGNORE_CASE).find(text?.trim() ?: return null) ?: return null
        val (pre, num, scale, post) = m.destructured
        val times = when (scale.lowercase()) { "k", "thousand" -> 1e3; "m", "million" -> 1e6; "b", "billion" -> 1e9; else -> 1.0 }
        val unit = post.trim()
        val dollars = unit.lowercase() in setOf("dollars", "dollar", "usd", "bucks")
        val value = num.replace(",", "").toDoubleOrNull() ?: return null
        return Amount(if (dollars) "$" else pre.trim(), value * times, if (dollars) "" else if (unit.length > 2) " $unit" else unit)
    }

    /** A full-screen scene from "KIND|...", on [line]; null when what it needs is missing. */
    private fun scene(id: String, a: List<String>, line: SmartPlanner.Line): Graphic? {
        fun at(i: Int) = a.getOrNull(i).orEmpty().trim()
        fun list(s: String, max: Int) = s.split(';').map { it.trim() }.filter { it.isNotEmpty() }.take(max)
        val spoken = (line.endMs - line.startMs + 400).coerceIn(0, 4500)
        val base = Graphic(id, GraphicType.SCENE, line.startMs, auto = false)
        /** The amount as it is said on that line: when it comes in, and its unit when the chat left that out. */
        val heard = GraphicDetector.detect(line.words)
        fun said(v: Double) = heard.firstOrNull { it.value == v || it.fromValue == v }
        fun onWord(v: Double): Long = said(v)?.atMs?.coerceAtLeast(line.startMs) ?: line.startMs
        fun Graphic.unit(): Graphic = said(value)?.takeIf { prefix.isEmpty() && suffix.isEmpty() }?.let { copy(prefix = it.prefix, suffix = it.suffix) } ?: this
        return when (at(0).lowercase()) {
            "words", "text" -> at(1).take(90).takeIf { it.length >= 2 }?.let { t ->
                base.copy(design = SceneKind.WORDS, label = t, durationMs = maxOf(1700L + t.split(' ').size * 160L, spoken).coerceIn(2000, 4500))
            }
            "number" -> amount(at(1))?.let { n ->
                base.copy(design = SceneKind.NUMBER, atMs = onWord(n.value), value = n.value, prefix = n.prefix, suffix = n.suffix, label = at(2).take(40), durationMs = 2600).unit()
            }
            "chart" -> {
                val ends = at(1).split(">", "→", " to ").map { amount(it) }
                val from = ends.firstOrNull() ?: return null
                val to = ends.getOrNull(1) ?: return null
                base.copy(
                    design = SceneKind.CHART, atMs = onWord(from.value), value = to.value, fromValue = from.value, prefix = to.prefix.ifEmpty { from.prefix },
                    suffix = to.suffix.ifEmpty { from.suffix }, label = at(2).take(28), durationMs = 3000,
                ).unit()
            }
            "list" -> list(at(2), 5).takeIf { it.size >= 2 }?.let { items ->
                base.copy(design = SceneKind.LIST, prefix = at(1).take(60), label = items.joinToString("\n"), durationMs = maxOf(1800L + items.size * 600L, spoken).coerceAtMost(4800))
            }
            "versus", "vs" -> list(at(1), 2).takeIf { it.size == 2 }?.let { (x, y) ->
                val n = list(at(2), 2).map { amount(it) }
                val l = n.getOrNull(0); val r = n.getOrNull(1)
                if (l != null && r != null) base.copy(design = SceneKind.VERSUS, label = "$x | $y", fromValue = l.value, value = r.value, prefix = r.prefix.ifEmpty { l.prefix }, suffix = r.suffix.ifEmpty { l.suffix }, durationMs = 3000)
                else base.copy(design = SceneKind.VERSUS, label = "$x | $y", durationMs = 2600)
            }
            "quote" -> at(1).take(160).takeIf { it.length >= 3 }?.let { t ->
                base.copy(design = SceneKind.QUOTE, label = t, prefix = at(2).take(30), durationMs = maxOf(1900L + t.split(' ').size * 170L, spoken).coerceIn(2400, 5000))
            }
            "icon", "topic" -> at(1).take(24).takeIf { it.isNotEmpty() }?.let { t ->
                val name = at(2).lowercase().takeIf { it in SmartPlanner.ICONS } ?: TopicDetector.lookup(t)?.second ?: "lightbulb"
                // It arrives as the thing is named, when it is named on that line.
                val word = line.words.firstOrNull { w -> w.text.lowercase().trim { !it.isLetterOrDigit() }.let { it.length > 2 && t.lowercase().contains(it) } }
                base.copy(design = SceneKind.ICON, atMs = ((word?.startMs ?: line.startMs) - 200).coerceAtLeast(0), label = t, suffix = name, durationMs = 2500)
            }
            "drawn" -> SceneArt.of(at(2))?.let { art ->
                base.copy(design = SceneKind.DRAWN, atMs = at(3).toLongOrNull()?.coerceAtLeast(0) ?: line.startMs, label = at(1).take(28), art = at(2), durationMs = art.lengthMs)
            }
            "you", "me" -> {
                val points = list(at(2), 3)
                if (at(1).isEmpty() && points.isEmpty()) null
                else base.copy(design = SceneKind.WITH_YOU, prefix = at(1).take(60), label = points.joinToString("\n"), durationMs = maxOf(2800L + points.size * 500L, spoken).coerceAtMost(4800))
            }
            else -> null
        }
    }

    /**
     * Adds [g]; pop-ups the app placed that would show at the same time make way for it (only one
     * graphic shows at a time), while ones the person added stay.
     */
    private fun Project.placed(g: Graphic): Project {
        val end = g.atMs + g.durationMs
        // Titles stay: they make room by themselves while something else is up there.
        val kept = graphics.filterNot { o -> o.auto && !o.isTitle && o.atMs < end && g.atMs < o.atMs + o.durationMs }
        return copy(graphics = (kept + g).sortedBy { it.atMs })
    }

    private val EFFECT_NAMES = mapOf(
        "viral" to "camera moves", "punch" to "cut zooms", "emoji" to "emoji", "bars" to "cinema bars",
        "vignette" to "vignette", "progress" to "progress bar", "fade" to "fades",
    )
    private val REMOVE_NAMES = mapOf(
        "titles" to "titles", "popups" to "pop-ups", "scenes" to "scenes", "text" to "text", "zooms" to "zooms", "broll" to "B-roll", "hook" to "hook title",
        "color" to "colour", "emoji" to "emoji", "intro" to "opening screen", "outro" to "ending screen", "badge" to "corner icon", "images" to "pictures", "image" to "pictures", "pictures" to "pictures", "logo" to "logo", "background" to "background", "notifications" to "notifications", "notification" to "notifications",
    )

    /** New screens drawn for one request. */
    const val MAX_DRAWN = 6

    /** The longest handle that still sits neatly in a corner. */
    private const val MAX_BADGE_TEXT = 22
}
