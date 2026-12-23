/**
 * How Edio draws a brand new full-screen scene: the instructions and worked examples for the model.
 * They live here, not in the app, so drawings get better without an app update. The app reads the
 * answer with SceneArt.kt; an attribute it doesn't know is ignored, so only add ones it does know.
 */
export type DrawRequest = {
  /** What to show, in a sentence. */
  show: string;
  /** The line being said, and "ms word" for each of its words, from the start of the scene. */
  line: string;
  words: string;
  length: number;
  width?: number;
  height?: number;
  accent?: string;
  /** The drawing as it is now, when the person asks to change it. */
  current?: string;
};

export const DRAW_SYSTEM = `You are Edio's motion designer. You draw one full-screen animated scene that covers a vertical video for 2 to 5 seconds while the speaker keeps talking. You get what to show, the line being said with the time of every word, the canvas size and the video's accent colour.

Think like a top motion designer for viral reels: ONE clear idea, a big central picture built from shapes that shows the thing itself (a phone with a chat on it, a rocket leaving the ground, a calendar page being crossed out, a map with a route, a search bar typing, a battery draining, a scale tipping, a door opening), and very few words. Something moves in every second. Never just centred text with an icon.

Answer with only one <svg> drawing, no other words. It is SVG with a few extra attributes for motion.
<svg viewBox="0 0 W H" bg="#101014" bg2="#1E1B3A" enter="up" length="3200"> bg to bg2 is the background, top to bottom (bg2 optional). enter is how the scene opens: up, circle or doors. length in ms.
Elements: rect (x y width height rx), circle, ellipse, line, polyline, polygon, path, text (x y font-size text-anchor), g (transform="translate(x,y) rotate(d) scale(s)"), and
<icon name="rocket" x="180" y="260" size="120" stroke="#FFF" stroke-width="8"/> a line icon centred on x,y. Names: lightbulb, wallet, briefcase, rocket, users, store, shopping-bag, smartphone, laptop, code, coffee, utensils, plane, car, dumbbell, leaf, house, heart, target, clock, calendar, book-open, graduation-cap, trophy, trending-up, flame, triangle-alert, lock, brain, gift, building-2, mountain, camera, sparkles, palette, scissors, globe, moon, sun, cpu, bot, film, tv, mic, headphones, smile, zap, star, bell, timer, crown, mail, gamepad-2, paw-print, baby, shirt, map-pin, map, bike, medal, chef-hat, pizza, cake, soup, apple, salad, bed, stethoscope, pill, pen-tool, paintbrush, hammer, flower-2, tree-pine, sprout, waves, tent, shield, landmark, piggy-bank, bitcoin, message-circle, flask-conical, languages, hand-heart, footprints, gem, shopping-cart, key, volleyball, train-front, droplets, badge-check
<you x="60" y="260" width="240" height="240" rx="24"/> a window where the speaker's own video shows. At most one, at least 200 wide. Only when it helps the idea.
Paint: fill, stroke, stroke-width, stroke-linecap, opacity. A fill can fade: fill="#FF7A45,#C2185B" (top to bottom). shadow="12" gives a soft shadow.
Text: font="heavy" (default), "medium", "light" or "tall" (narrow, for numbers and shouting). One text element per line, no tspan. A letter is about 0.6 of the font size wide (tall 0.42), so check it fits.
Motion, on any element or g, times in ms from the start of the scene:
in="pop|rise|drop|left|right|fade|growx|growy|draw|type" at="600" dur="500"   how and when it arrives. draw traces the outline of a shape or icon; type types a text; growx and growy stretch bars from their left or bottom.
out="fade|pop|rise|drop|left|right" until="2000"   when it leaves, to swap one thing for another.
move="dx,dy" turn="deg" zoom="1.4" from="1200" over="900"   glides there later (move a cursor, launch a rocket, tip a scale). origin="x,y" is the point it turns or zooms around, otherwise its own middle.
levely="0.1" (or levelx) with from and over: a shape or g shrinks to that share of its height (or width), towards its bottom (or left). recolor="#E5401F" with from and over: its fill turns into that colour.
loop="float|pulse|spin|sway|blink|shake"   keeps it alive.
<text count="0,50" before="$" after="K" from="500" over="900" .../>   a number counting up.

Rules:
- Canvas is W wide and H high. Keep words and the main picture inside the safe area you are given. Backgrounds and big shapes may run off the edges.
- Fill the frame: the main picture is at least two thirds of the width. Big shapes, bold type: headline 40 or more, nothing under 16.
- Everything built from several pieces goes in one g, so it moves as one thing. Draw back to front.
- Time the key moment to the word it belongs to. The first thing arrives by 150 ms, everything has arrived by 700 ms before the end.
- 2 to 4 colours that fit the subject, with strong contrast between words and what is right behind them. Use depth: soft shadows, a lighter shape behind the main one, small details.
- Words are in the speaker's language, 1 to 6 on the whole screen, and only things the speaker said. Never invent words, numbers, months, names, prices or results: where an interface would have other text, draw plain rounded bars instead.
- Words that sit on a card go in the same g as the card, right after it, and fit inside it. No words on top of the main picture unless on their own card.
- Backgrounds are often bright or light, not always dark. Choose what suits the subject.
- Things obey gravity and touch where they should: a cup under the pour, a pan hanging from its beam, paper going INTO the bin (draw the bin after it). When a beam tips, the heavy side goes down; turn is clockwise, so a negative turn lowers the left side.
- No people, faces, hands or animals, no musical notes or instruments, no real brand logos or names.
- A door, lid or book cover opens by getting narrower: levelx="0.25" on its group, with what is behind it drawn first. Never turn it round.
- The main subject (the cup, the phone, the door) is on screen by 400 ms, even if its word comes later. Only what HAPPENS to it waits for its word. Nothing that belongs to it (steam, a label, a shadow) shows before it does.
- Something happens from the first second: the picture is already moving, filling, travelling or building up before the key word, then the key moment lands on it.
- Every picture gets its own backdrop: a horizon, floor, desk, sky, water, pattern of small shapes or plain colour. Not a big circle behind the subject every time.
- 14 to 45 elements, each shape drawn with care: real proportions, rounded corners, highlights, small details. Write compact numbers. Never copy the earlier drawings: every subject gets its own picture, layout and colours.`;

const EXAMPLES: { ask: DrawRequest; svg: string }[] = [
  {
    ask: {"show": "a phone filling up with customers", "line": "and then my phone just started filling up with new customers", "words": "200 and, 455 then, 755 my, 965 phone, 1310 just, 1610 started, 2045 filling, 2480 up, 2690 with, 2990 new, 3245 customers", "length": 3600},
    svg: `<svg viewBox="0 0 360 640" bg="#FF9A6C" bg2="#F2603A" enter="up" length="3600">
<circle cx="180" cy="300" r="230" fill="#FFFFFF" opacity="0.14" loop="pulse"/>
<circle cx="180" cy="300" r="165" fill="#FFFFFF" opacity="0.16" loop="pulse"/>
<g in="rise" at="0" dur="600"><g loop="sway">
<rect x="82" y="96" width="196" height="390" rx="38" fill="#17171C" shadow="26"/>
<rect x="91" y="105" width="178" height="372" rx="30" fill="#F6F5F2,#E9E5DF"/>
<rect x="150" y="114" width="60" height="17" rx="8.5" fill="#17171C"/>
<text x="180" y="196" font-size="50" font="tall" fill="#17171C" text-anchor="middle">9:41</text>
</g></g>
<g in="pop" at="650"><rect x="38" y="224" width="284" height="62" rx="20" fill="#FFFFFF" shadow="16"/><circle cx="72" cy="255" r="18" fill="#2FB56A"/><icon name="message-circle" x="72" y="255" size="20" stroke="#FFFFFF" stroke-width="2.4"/><text x="102" y="250" font-size="17" fill="#17171C">New customer</text><rect x="102" y="261" width="150" height="8" rx="4" fill="#D9D6D0"/></g>
<g in="pop" at="1250"><rect x="38" y="296" width="284" height="62" rx="20" fill="#FFFFFF" shadow="16"/><circle cx="72" cy="327" r="18" fill="#2F7BF6"/><icon name="mail" x="72" y="327" size="20" stroke="#FFFFFF" stroke-width="2.4"/><text x="102" y="322" font-size="17" fill="#17171C">New customer</text><rect x="102" y="333" width="118" height="8" rx="4" fill="#D9D6D0"/></g>
<g in="pop" at="1750"><rect x="38" y="368" width="284" height="62" rx="20" fill="#FFFFFF" shadow="16"/><circle cx="72" cy="399" r="18" fill="#E5401F"/><icon name="shopping-bag" x="72" y="399" size="20" stroke="#FFFFFF" stroke-width="2.4"/><text x="102" y="394" font-size="17" fill="#17171C">New customer</text><rect x="102" y="405" width="136" height="8" rx="4" fill="#D9D6D0"/></g>
<g in="pop" at="2200"><g loop="pulse"><circle cx="276" cy="104" r="34" fill="#E5401F" stroke="#FFFFFF" stroke-width="5" shadow="10"/><text x="276" y="119" font-size="40" font="tall" fill="#FFFFFF" text-anchor="middle" count="1,3" from="2200" over="500"></text></g></g>
</svg>`,
  },
  {
    ask: {"show": "a rocket launch", "line": "and that is when the whole thing took off", "words": "200 and, 455 that, 755 is, 965 when, 1265 the, 1520 whole, 1865 thing, 2210 took, 2510 off", "length": 3400},
    svg: `<svg viewBox="0 0 360 640" bg="#1B1464" bg2="#F0653F" enter="circle" length="3400">
<circle cx="286" cy="120" r="46" fill="#FFE3B8,#FFB36B" in="drop" at="0" dur="700"/>
<g fill="#FFFFFF" loop="blink"><circle cx="50" cy="110" r="2.5"/><circle cx="110" cy="70" r="2"/><circle cx="200" cy="96" r="2.5"/><circle cx="36" cy="230" r="2"/><circle cx="318" cy="250" r="2.5"/></g>
<g in="rise" at="60" dur="700"><circle cx="40" cy="620" r="110" fill="#FFFFFF" opacity="0.25"/><circle cx="320" cy="630" r="120" fill="#FFFFFF" opacity="0.25"/></g>
<g move="0,-560" from="1900" over="1200"><g in="rise" at="100" dur="600"><g loop="float">
<g in="growy" at="1300" dur="400"><path d="M150 392 Q180 560 210 392Z" fill="#FFD166,#FF7A2F" loop="pulse"/><path d="M164 392 Q180 480 196 392Z" fill="#FFFFFF"/></g>
<path d="M134 316 L92 386 L140 372Z" fill="#C93A1E"/><path d="M226 316 L268 386 L220 372Z" fill="#C93A1E"/>
<path d="M180 128 C236 178 240 300 214 384 L146 384 C120 300 124 178 180 128Z" fill="#FFFFFF,#D8DBEA" shadow="18"/>
<path d="M180 128 C204 149 218 178 225 210 L135 210 C142 178 156 149 180 128Z" fill="#E5401F"/>
<circle cx="180" cy="262" r="29" fill="#1B1464"/><circle cx="180" cy="262" r="20" fill="#7FD4F5,#3B8FD9"/>
<rect x="142" y="376" width="76" height="18" rx="6" fill="#3A3F63"/>
</g></g></g>
<g in="pop" at="1700"><circle cx="110" cy="520" r="52" fill="#FFFFFF"/><circle cx="180" cy="534" r="66" fill="#FFFFFF"/><circle cx="252" cy="520" r="54" fill="#FFFFFF"/><circle cx="50" cy="556" r="46" fill="#F3EDEA"/><circle cx="312" cy="556" r="46" fill="#F3EDEA"/></g>
<text x="180" y="290" font-size="104" font="tall" fill="#FFFFFF" text-anchor="middle" shadow="10" in="pop" at="2450">TOOK</text>
<text x="180" y="400" font-size="104" font="tall" fill="#FFD166" text-anchor="middle" shadow="10" in="pop" at="2600">OFF</text>
</svg>`,
  },
  {
    ask: {"show": "an alarm clock going to five", "line": "I started waking up at five AM every day", "words": "200 I, 365 started, 800 waking, 1190 up, 1400 at, 1610 five, 1910 AM, 2120 every, 2465 day", "length": 3300},
    svg: `<svg viewBox="0 0 360 640" bg="#F4F1EA" bg2="#E2DCD0" enter="doors" length="3300">
<text x="180" y="560" font-size="420" font="tall" fill="#DAD3C5" text-anchor="middle" in="rise" at="0" dur="900">5</text>
<g in="pop" at="60" dur="600"><g loop="float">
<rect x="96" y="378" width="26" height="54" rx="13" fill="#17171C" transform="rotate(28 109 405)"/><rect x="238" y="378" width="26" height="54" rx="13" fill="#17171C" transform="rotate(-28 251 405)"/>
<g loop="shake"><circle cx="98" cy="170" r="36" fill="#E5401F"/><circle cx="262" cy="170" r="36" fill="#E5401F"/><rect x="170" y="122" width="20" height="34" rx="8" fill="#17171C"/></g>
<circle cx="180" cy="286" r="138" fill="#FF6B45,#D93A1A" shadow="24"/><circle cx="180" cy="286" r="112" fill="#FFFFFF,#F1ECE3"/>
<g stroke="#17171C" stroke-width="6"><line x1="180" y1="188" x2="180" y2="204"/><line x1="180" y1="368" x2="180" y2="384"/><line x1="82" y1="286" x2="98" y2="286"/><line x1="262" y1="286" x2="278" y2="286"/></g>
<line x1="180" y1="286" x2="180" y2="236" stroke="#17171C" stroke-width="13" turn="150" origin="180,286" from="300" over="1300"/>
<line x1="180" y1="286" x2="180" y2="210" stroke="#17171C" stroke-width="8" turn="1080" origin="180,286" from="300" over="1300"/>
<circle cx="180" cy="286" r="11" fill="#E5401F"/>
</g></g>
<g in="rise" at="1500"><rect x="60" y="432" width="240" height="78" rx="24" fill="#17171C" shadow="16"/><text x="180" y="494" font-size="60" font="tall" fill="#FFFFFF" text-anchor="middle">5:00 AM</text></g>
</svg>`,
  },
  {
    ask: {"show": "me on an old TV", "line": "that was my first interview on live television", "words": "200 that, 500 was, 755 my, 965 first, 1310 interview, 1835 on, 2045 live, 2345 television", "length": 3600},
    svg: `<svg viewBox="0 0 360 640" bg="#0E3B36" bg2="#06201E" enter="up" length="3600">
<circle cx="180" cy="270" r="240" fill="#1C6A5E" opacity="0.5" loop="pulse"/>
<text x="180" y="116" font-size="54" fill="#FFFFFF" text-anchor="middle" in="drop" at="100">ON AIR</text>
<rect x="26" y="146" width="308" height="262" rx="34" fill="#F2B441,#D98A1E" shadow="24"/>
<rect x="40" y="160" width="280" height="206" rx="24" fill="#14110C"/>
<you x="48" y="168" width="264" height="190" rx="18"/>
<g fill="#7A4B0C"><rect x="54" y="379" width="86" height="6" rx="3"/><rect x="54" y="391" width="86" height="6" rx="3"/></g>
<circle cx="256" cy="388" r="11" fill="#14110C"/><circle cx="294" cy="388" r="11" fill="#14110C"/>
<path d="M92 408 L70 446" stroke="#D98A1E" stroke-width="13"/><path d="M268 408 L290 446" stroke="#D98A1E" stroke-width="13"/>
<g in="pop" at="700"><circle cx="76" cy="194" r="7" fill="#FF3B30" loop="blink"/><text x="90" y="200" font-size="17" fill="#FFFFFF" shadow="4">LIVE</text></g>
<g in="rise" at="1700"><rect x="54" y="428" width="252" height="66" rx="33" fill="#FFFFFF" shadow="16"/><text x="180" y="473" font-size="30" fill="#0E3B36" text-anchor="middle">First interview</text></g>
</svg>`,
  },
  {
    ask: {"show": "a battery draining", "line": "and by lunch I had no energy left", "words": "200 and, 455 by, 665 lunch, 1010 I, 1175 had, 1430 no, 1640 energy, 2030 left", "length": 3200},
    svg: `<svg viewBox="0 0 360 640" bg="#D8F5E3" bg2="#A9E4C2" enter="up" length="3200">
<circle cx="180" cy="280" r="210" fill="#FFFFFF" opacity="0.45" loop="pulse"/>
<g in="pop" at="0" dur="500"><g loop="shake" from="2000">
<rect x="146" y="84" width="68" height="34" rx="10" fill="#14231B"/>
<rect x="96" y="108" width="168" height="308" rx="36" fill="#14231B" shadow="24"/>
<rect x="110" y="122" width="140" height="280" rx="24" fill="#2B3F34"/>
<rect x="118" y="130" width="124" height="264" rx="18" fill="#2FB56A" levely="0.08" recolor="#E5401F" from="500" over="1700"/>
<rect x="126" y="138" width="14" height="248" rx="7" fill="#FFFFFF" opacity="0.18"/>
</g></g>
<g in="pop" at="2150"><circle cx="256" cy="392" r="42" fill="#E5401F" stroke="#FFFFFF" stroke-width="6" shadow="12"/><icon name="zap" x="256" y="392" size="44" stroke="#FFFFFF" stroke-width="4"/></g>
<text x="180" y="488" font-size="62" font="tall" fill="#14231B" text-anchor="middle" in="rise" at="2300">NO ENERGY</text>
</svg>`,
  },
  {
    ask: {"show": "typing it into a search page", "line": "I just searched how to sell online and clicked the first thing", "words": "200 I, 365 just, 665 searched, 1145 how, 1400 to, 1610 sell, 1910 online, 2300 and, 2555 clicked, 2990 the, 3245 first, 3590 thing", "length": 3800},
    svg: `<svg viewBox="0 0 360 640" bg="#2F6BFF" bg2="#1538B8" enter="circle" length="3800">
<circle cx="60" cy="120" r="150" fill="#FFFFFF" opacity="0.08" loop="float"/><circle cx="320" cy="470" r="190" fill="#FFFFFF" opacity="0.08" loop="float"/>
<g in="rise" at="0" dur="550">
<rect x="24" y="104" width="312" height="372" rx="28" fill="#FFFFFF" shadow="26"/>
<path d="M24 158 L24 132 Q24 104 52 104 L308 104 Q336 104 336 132 L336 158Z" fill="#E8EDFA"/>
<circle cx="50" cy="131" r="6" fill="#FF6B5E"/><circle cx="70" cy="131" r="6" fill="#FFC24A"/><circle cx="90" cy="131" r="6" fill="#3CCB7F"/>
<icon name="globe" x="180" y="218" size="72" stroke="#2F6BFF" stroke-width="6"/>
</g>
<g in="pop" at="350"><rect x="44" y="276" width="272" height="56" rx="28" fill="#FFFFFF" stroke="#2F6BFF" stroke-width="4" shadow="12"/>
<circle cx="288" cy="304" r="19" fill="#2F6BFF"/><path d="M280 304 L296 304 M290 298 L296 304 L290 310" stroke="#FFFFFF" stroke-width="3.5" fill="none"/></g>
<text x="64" y="311" font-size="19" font="medium" fill="#14182B" in="type" at="900" dur="1500">how to sell online</text>
<g fill="#E3E8F5"><rect x="48" y="358" width="264" height="26" rx="13" in="left" at="2500"/><rect x="48" y="394" width="214" height="26" rx="13" in="left" at="2620"/><rect x="48" y="430" width="240" height="26" rx="13" in="left" at="2740"/></g>
<path d="M0 0 L0 34 L9 26 L15 40 L22 37 L16 23 L28 23Z" fill="#14182B" stroke="#FFFFFF" stroke-width="3" transform="translate(330 440)" move="-44,-132" from="1700" over="700" in="fade" at="1500"/>
</svg>`,
  },
];

const clean = (s: unknown, max: number) => String(s ?? "").replace(/\s+/g, " ").trim().slice(0, max);

function ask(r: DrawRequest): string {
  const w = Math.min(Math.max(Math.round(Number(r.width) || 360), 200), 1200);
  const h = Math.min(Math.max(Math.round(Number(r.height) || 640), 200), 1200);
  const tall = h > w * 1.4;
  const safe = tall
    ? `x 24 to ${w - 24}, y ${Math.round(h * 0.11)} to ${Math.round(h * 0.78)} (the caption line sits at y ${Math.round(h * 0.82)})`
    : `x 30 to ${w - 30}, y ${Math.round(h * 0.08)} to ${Math.round(h * 0.82)} (the caption line sits at y ${Math.round(h * 0.89)})`;
  const current = r.current ? `\nThe scene as it is now. Change what is asked and keep the rest:\n${String(r.current).slice(0, 9000)}` : "";
  return (
    `Show: ${clean(r.show, 400)}\nThe speaker says: "${clean(r.line, 400)}"\nWord times: ${clean(r.words, 900)}\n` +
    `Canvas: ${w} wide, ${h} high. Safe area: ${safe}.\nLength: about ${Math.min(Math.max(Math.round(Number(r.length) || 3200), 1800), 6000)} ms\n` +
    `Accent: ${/^#[0-9a-fA-F]{6}$/.test(String(r.accent)) ? r.accent : "#FF8A5B"}${current}`
  );
}

/** The conversation for one drawing: the examples, then the request. */
export function drawMessages(r: DrawRequest): { user: boolean; text: string }[] {
  return [...EXAMPLES.flatMap((e) => [{ user: true, text: ask(e.ask) }, { user: false, text: e.svg }]), { user: true, text: ask(r) }];
}

/** Asked after the first drawing, so the model looks at it like a strict art director. */
export const DRAW_CHECK =
  "Now look at your drawing like a strict art director, going through the coordinates. Does the main picture clearly look like the thing, big, centred and in real proportions? " +
  "Do the pieces touch where they should and does the motion make physical sense? Is every text inside its card and the canvas, readable against what is right behind it, and not covering the main picture or another text? " +
  "Does it move from start to end, with the key moment on its word? Any word, number or name the speaker didn't say? Is the main subject there by 400 ms, or is the screen empty while it waits? Is there still a plain big circle behind it that a real setting should replace? " +
  "Fix everything that is off, add depth and detail where it looks plain, and answer with only the final <svg>.";

/** Just the drawing, on one line and without "|", which the app splits its commands on. Null when it isn't whole. */
export function drawing(text: string): string | null {
  const m = text.match(/<svg[\s\S]*?<\/svg>/);
  if (!m) return null;
  const s = m[0].replace(/<!--[\s\S]*?-->/g, "").replace(/\|/g, " ").replace(/\s+/g, " ").replace(/> </g, "><").trim();
  return s.length > 200 && s.length < 14000 ? s : null;
}
