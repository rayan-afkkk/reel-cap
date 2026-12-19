package com.reelcap.app.smart

import com.reelcap.app.data.CaptionPosition
import com.reelcap.app.data.CaptionSize
import com.reelcap.app.data.ColorFilterKind
import com.reelcap.app.data.ColorGrade
import com.reelcap.app.data.EditStyle
import com.reelcap.app.data.EditStyles
import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicLook
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Project
import com.reelcap.app.data.Templates
import com.reelcap.app.data.withCaptionStyle
import java.util.UUID

/**
 * The editor chat, kept free of Android so it can be unit-tested.
 *
 * The person writes what they want ("make it hype", "zoom when I say the price", "warmer colours").
 * The on-device model reads that with the numbered transcript and the current edit, and answers in a
 * tiny line format held by [GRAMMAR]: a short reply to show in the chat, then the edits. [apply] turns
 * those edits into a new [Project]; anything it can't place is skipped.
 */
object ChatPlanner {

    /** An earlier exchange, so a follow-up like "smaller" knows what it refers to. */
    data class Turn(val user: String, val reply: String)

    /** What one answer did: the new project, the reply to show and a short list of what changed. */
    data class Outcome(val project: Project, val say: String, val changes: List<String>)

    /** Caption looks the model may pick, by id, with words it can match a request to. */
    private val CAPTIONS = listOf(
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
    )

    private val FILTERS = ColorFilterKind.entries.map { it.name.lowercase() }
    private val EFFECTS = listOf("viral", "punch", "emoji", "bars", "vignette", "progress", "fade")
    private val REMOVABLE = listOf("popups", "text", "zooms", "broll", "hook", "color", "emoji")

    private val SYSTEM = """
You are Edio, a friendly video editor inside a phone app. First the user sends the numbered transcript of their short vertical video. Read all of it carefully and answer with:
brief|What the video is about and its key moments, with line numbers, in two or three short sentences
end
After that the user asks for changes in a chat, each with the current edit. Remember the video and the chat, and answer each request.

Answer in exactly this format, one item per line:
say|Your reply to the user, one or two short sentences, in the language the user wrote in
then the edits, if any:
style|NAME                 a whole edit style: tutorial (clean, light cards, steady), hype (fast, loud, punchy), podcast (calm talk), story (warm, emotional), business (sharp, clean)
captions|ID                caption look: ${CAPTIONS.joinToString("; ") { "${it.first} (${it.second})" }}
grade|FILTER               colour: ${FILTERS.joinToString(", ")}
size|S, size|M, size|L, size|XL      caption size
place|top, place|middle, place|bottom   where captions sit
on|EFFECT and off|EFFECT   effects: viral (camera moves and big-word slams), punch (zoom at every cut), emoji, bars (cinema bars), vignette, progress (progress bar), fade (fade in and out)
cuts|on and cuts|off       cut out pauses and filler words, or keep them
look|dark, look|light, look|color, look|auto   colour of pop-ups and cards
hook|1|Title               a 2 to 5 word title over the first seconds
pop|LINE|Label|icon        a small pop-up naming the thing said on that line
list|LINE|A;B;C            a list, when the speaker lists 3 or more things
quote|LINE|Quote           the punchline on screen, in the speaker's words
cta|LINE|Text              a follow or save prompt
text|LINE|Text             any short text on screen at that line
heading|LINE|Text          a big section heading, for a new part of the video
card|LINE|Text             a full-screen card with a few big words, to make one idea land
prompt|LINE|Text           a chat window that types out what the speaker says to type into an app
checklist|LINE|A;B;C       a checklist that ticks itself off
step|LINE|N|TOTAL|Label    a "STEP 2 / 6" label where the speaker starts step N of TOTAL
zoom|LINE                  punch in on that line
remove|WHAT                take out: ${REMOVABLE.joinToString(", ")}
Finish with: end

Rules:
- Do what the user asked and nothing else. For a general wish ("make it better", "make it viral") pick a few edits that fit this video.
- If they ask for something Edio can't do, say so kindly and make no edit. Edio never adds music or sound effects, and can't change what the speaker said.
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

    private const val START = "<|im_start|>"
    private const val END = "<|im_end|>\n"
    /** Opens an answer with an empty thinking block, so the model answers straight away. */
    private const val ANSWER = "<|im_start|>assistant\n<think>\n\n</think>\n\n"

    private fun ask(edit: String, text: String) = "${START}user\nCurrent edit: $edit\nRequest: $text$END"

    /** One line describing the edit as it is now, so the model knows what "more" or "less" means. */
    fun describe(p: Project): String {
        val caption = Templates.byId(p.style.templateId)?.name ?: p.style.type.label
        val e = p.effects
        val on = buildList {
            if (e.viral) add("viral"); if (e.punchCuts) add("punch"); if (e.emojiPops) add("emoji")
            if (e.cinemaBars) add("bars"); if (e.vignette) add("vignette"); if (e.progressBar) add("progress")
            if (e.fadeIn || e.fadeOut) add("fade")
        }
        val pops = p.graphics.count { it.type != GraphicType.TEXT }
        val texts = p.graphics.count { it.type == GraphicType.TEXT }
        fun n(k: Int, one: String) = if (k == 0) "no ${one}s" else if (k == 1) "1 $one" else "$k ${one}s"
        return "captions $caption, size ${p.style.size.label}; colour ${p.grade.filter.label}; effects ${on.joinToString(", ").ifEmpty { "none" }}; " +
            "cuts ${if (p.cutSilences) "on" else "off"}; ${n(pops, "pop-up")}; ${n(texts, "text")}; ${n(p.zooms.size, "zoom")}; ${n(p.broll.size, "B-roll")}."
    }

    /**
     * The part of the chat the model reads once per video: instructions, examples and the numbered
     * transcript, ending where the model writes its brief (held by [BRIEF_GRAMMAR]). Its memory
     * after the brief is kept, so each request only adds [turnPrompt]. The transcript is shortened
     * to keep the whole near [budget] (characters, letters beyond Latin counting double), keeping
     * every line number so edits still land on the right words.
     */
    fun memoryPrompt(lines: List<SmartPlanner.Line>, budget: Int = 13_500): String {
        val head = buildString {
            append(START).append("system\n").append(SYSTEM).append(END)
            EXAMPLES.forEach { ex ->
                append(START).append("user\nTranscript:\n").append(ex.transcript).append(END)
                append(START).append("assistant\n").append(ex.brief).append("\nend").append(END)
                ex.turns.forEach { (edit, req, answer) ->
                    append(ask(edit, req))
                    append(START).append("assistant\n").append(answer).append(END)
                }
            }
        }
        val room = (budget - weight(head) - 200).coerceAtLeast(1500)
        var cap = 220
        var transcript: String
        do {
            transcript = lines.joinToString("\n") { l -> "${l.index}: ${l.text.let { if (it.length > cap) it.take(cap).trimEnd() + "…" else it }}" }
            cap -= 20
        } while (weight(transcript) > room && cap > 30)
        while (weight(transcript) > room && transcript.contains('\n')) transcript = transcript.substringBeforeLast('\n')
        return head + START + "user\nTranscript:\n" + transcript.ifEmpty { "(no speech)" } + END + ANSWER
    }

    /** The brief the model writes after reading the transcript. */
    val BRIEF_GRAMMAR: String = """
root ::= "brief|" sw (" " sw){3,59} "\n" "end"
sw ::= [^ |\n\u2E80-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFFEF]{1,24}
""".trim()

    /** The brief's text, without its markers. */
    fun brief(answer: String): String = answer.lineSequence().map { it.trim() }
        .firstOrNull { it.startsWith("brief|") }?.removePrefix("brief|")?.trim().orEmpty()

    /**
     * One request, read after the memory: closes the brief, recalls the last few turns of the chat
     * and asks with the edit as it is now. Kept short, since this is what each message costs.
     */
    fun turnPrompt(request: String, project: Project, history: List<Turn> = emptyList()): String = buildString {
        append(END)
        history.takeLast(4).forEach { t ->
            append(START).append("user\nRequest: ").append(t.user.take(200).replace('\n', ' ')).append(END)
            append(START).append("assistant\nsay|").append(t.reply.take(200).replace('\n', ' ')).append("\nend").append(END)
        }
        append(ask(describe(project), request.trim().replace('\n', ' ').take(400)))
        append(ANSWER)
    }

    /** Everything at once, for a model with no memory of the video yet (and for tests). */
    fun prompt(request: String, lines: List<SmartPlanner.Line>, project: Project, history: List<Turn> = emptyList(), brief: String = ""): String =
        memoryPrompt(lines) + "brief|" + brief.ifBlank { "A short video." } + "\nend" + turnPrompt(request, project, history)

    /** Rough size of [s] for the model: Latin letters count once, others twice. */
    internal fun weight(s: String): Int {
        var n = 0
        for (c in s) n += if (c.code < 0x250) 1 else 2
        return n
    }

    /** Holds the answer to the format above. CJK characters are kept out (the model drifts into them). */
    val GRAMMAR: String = """
root ::= say "\n" (act "\n"){0,12} "end"
say ::= "say|" sw (" " sw){0,44}
act ::= style | captions | grade | size | place | toggle | cuts | look | hook | pop | list | quote | cta | text | heading | card | prompt | checklist | step | zoom | remove
style ::= "style|" (${EditStyle.entries.joinToString(" | ") { "\"${it.name.lowercase()}\"" }})
captions ::= "captions|" (${CAPTIONS.joinToString(" | ") { "\"${it.first}\"" }})
grade ::= "grade|" (${FILTERS.joinToString(" | ") { "\"$it\"" }})
size ::= "size|" ("S" | "M" | "L" | "XL")
place ::= "place|" ("top" | "middle" | "bottom")
toggle ::= ("on|" | "off|") (${EFFECTS.joinToString(" | ") { "\"$it\"" }})
cuts ::= "cuts|" ("on" | "off")
look ::= "look|" ("dark" | "light" | "color" | "auto")
hook ::= "hook|" num "|" cap (" " qw){1,5}
pop ::= "pop|" num "|" cap (" " qw){0,4} "|" icon
list ::= "list|" num "|" note ";" note ";" note (";" note){0,2}
quote ::= "quote|" num "|" qw (" " qw){2,11}
cta ::= "cta|" num "|" qw (" " qw){1,6}
text ::= "text|" num "|" qw (" " qw){0,7}
heading ::= "heading|" num "|" qw (" " qw){0,5}
card ::= "card|" num "|" qw (" " qw){0,7}
prompt ::= "prompt|" num "|" qw (" " qw){1,24}
checklist ::= "checklist|" num "|" note ";" note ";" note (";" note){0,2}
step ::= "step|" num "|" [1-9] "|" [1-9] "|" qw (" " qw){0,4}
zoom ::= "zoom|" num
remove ::= "remove|" (${REMOVABLE.joinToString(" | ") { "\"$it\"" }})
num ::= [1-9] [0-9]?
note ::= qw (" " qw){0,4}
cap ::= [^ a-z|;\n\u2E80-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFFEF] [^ |;\n\u2E80-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFFEF]{0,15}
qw ::= [^ |;\n\u2E80-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFFEF]{1,16}
sw ::= [^ |\n\u2E80-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFFEF]{1,24}
icon ::= ${SmartPlanner.ICONS.joinToString(" | ") { "\"$it\"" }}
""".trim()

    /** The reply line of an answer, or null when there is none. */
    fun said(answer: String): String? = answer.lineSequence().map { it.trim() }
        .firstOrNull { it.startsWith("say|") }?.removePrefix("say|")?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Applies [answer] to [project]. Pop-ups, lists, quotes, zooms and text use the transcript
     * [lines]; everything added here counts as the user's own, so Smart edit later keeps it.
     */
    fun apply(answer: String, project: Project, lines: List<SmartPlanner.Line> = SmartPlanner.lines(project.groups.flatMap { it.words })): Outcome {
        var p = project
        val changes = mutableListOf<String>()
        val placed = StringBuilder() // pop, list, quote and zoom lines, placed together by SmartPlanner
        val byIndex = lines.associateBy { it.index }
        fun id() = UUID.randomUUID().toString().take(10)
        fun note(s: String) { if (s !in changes) changes += s }

        for (raw in answer.lineSequence()) {
            val parts = raw.trim().split('|').map { it.trim() }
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
                    p = p.copy(cutSilences = v, cutFillers = v).withDerived()
                    note(if (v) "Pauses cut" else "Pauses kept")
                }
                "look" -> GraphicLook.entries.firstOrNull { it.name.equals(arg, true) }?.let { l ->
                    p = p.copy(effects = p.effects.copy(graphicLook = l)); note("${l.label} cards")
                }
                "remove" -> {
                    p = when (arg) {
                        "popups" -> p.copy(graphics = p.graphics.filter { it.type == GraphicType.TEXT })
                        "text" -> p.copy(graphics = p.graphics.filter { it.type != GraphicType.TEXT })
                        "zooms" -> p.copy(zooms = emptyList(), autoZoom = false)
                        "broll" -> p.copy(broll = emptyList())
                        "hook" -> {
                            val start = lines.firstOrNull()?.startMs ?: 0L
                            p.copy(graphics = p.graphics.filterNot { it.type == GraphicType.TEXT && it.atMs <= start + 1500 }, effects = p.effects.copy(hookText = ""))
                        }
                        "color" -> p.copy(grade = ColorGrade())
                        "emoji" -> p.copy(effects = p.effects.copy(emojiPops = false))
                        else -> p
                    }
                    REMOVE_NAMES[arg]?.let { note("Removed $it") }
                }
                "text" -> {
                    val line = arg.toIntOrNull()?.let { byIndex[it] } ?: continue
                    val t = parts.getOrNull(2)?.takeIf { it.length >= 2 } ?: continue
                    val g = Graphic(id(), GraphicType.TEXT, line.startMs, 2600, label = t, auto = false, design = 0, y = 0.3f)
                    p = p.copy(graphics = (p.graphics + g).sortedBy { it.atMs }); note("Text on screen")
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
                    val g = Graphic(id(), GraphicType.TEXT, start, 2600, label = t, auto = false, design = 1, y = 0.2f)
                    // One title: a new one replaces the old.
                    p = p.copy(graphics = (p.graphics.filterNot { it.type == GraphicType.TEXT && it.atMs <= start + 1500 } + g).sortedBy { it.atMs })
                    note("Hook title")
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
            val plan = SmartPlanner.parse(placed.toString(), lines, p.graphics)
            if (plan.graphics.isNotEmpty()) {
                p = p.copy(graphics = (p.graphics + plan.graphics.map { it.copy(auto = false) }).sortedBy { it.atMs }, graphicsDetected = true, topicsDetected = true)
                plan.graphics.groupBy { it.type }.forEach { (type, gs) ->
                    note(when (type) { GraphicType.LIST -> "List"; GraphicType.QUOTE -> "Quote"; else -> if (gs.size == 1) "1 pop-up" else "${gs.size} pop-ups" })
                }
            }
            val zooms = plan.zooms.filter { z -> p.zooms.none { kotlin.math.abs(it.atMs - z.atMs) < 1200 } }.map { it.copy(auto = false) }
            if (zooms.isNotEmpty()) {
                p = p.copy(zooms = (p.zooms + zooms).sortedBy { it.atMs })
                note(if (zooms.size == 1) "1 zoom" else "${zooms.size} zooms")
            }
        }

        val say = said(answer) ?: if (changes.isEmpty()) "I couldn't find anything to change for that. Try saying it another way." else "Done."
        return Outcome(p, say, changes)
    }

    /**
     * Adds [g]; pop-ups the app placed that would show at the same time make way for it (only one
     * graphic shows at a time), while ones the person added stay.
     */
    private fun Project.placed(g: Graphic): Project {
        val end = g.atMs + g.durationMs
        val kept = graphics.filterNot { o -> o.auto && o.atMs < end && g.atMs < o.atMs + o.durationMs }
        return copy(graphics = (kept + g).sortedBy { it.atMs })
    }

    private val EFFECT_NAMES = mapOf(
        "viral" to "camera moves", "punch" to "cut zooms", "emoji" to "emoji", "bars" to "cinema bars",
        "vignette" to "vignette", "progress" to "progress bar", "fade" to "fades",
    )
    private val REMOVE_NAMES = mapOf(
        "popups" to "pop-ups", "text" to "text", "zooms" to "zooms", "broll" to "B-roll", "hook" to "hook title",
        "color" to "colour", "emoji" to "emoji",
    )
}
