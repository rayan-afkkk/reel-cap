// Renders index.html to an MP4, frame by frame (needs Playwright with Chromium, and ffmpeg).
//   node art/film/render.js --out edio-film.mp4 [--fps 60] [--workers 4]
//   node art/film/render.js --events events.json                       (when each sound plays; sound.py turns it into sound.wav)
//   node art/film/render.js --stills 1.5,4,9.2 --out stills/      (a few frames as JPEGs, to check the layout)
// --audio sound.wav adds the sound track (sound effects only, no music).
const { chromium } = require('playwright');
const { spawn, execFileSync } = require('child_process');
const fs = require('fs'), path = require('path');

const args = process.argv.slice(2);
const opt = (k, d) => { const i = args.indexOf('--' + k); return i >= 0 ? args[i + 1] : d; };
const pageFile = path.join(__dirname, 'index.html');

async function open() {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1080, height: 1920 }, deviceScaleFactor: 1 });
  await page.goto('file://' + pageFile);
  await page.evaluate(() => window.ready);
  return { browser, page };
}

(async () => {
  const stills = opt('stills');
  if (stills) {
    const out = path.resolve(opt('out', 'stills'));
    fs.mkdirSync(out, { recursive: true });
    const { browser, page } = await open();
    for (const s of stills.split(',')) {
      await page.evaluate(t => window.draw(t), +s);
      await page.screenshot({ path: path.join(out, `t${(+s).toFixed(2).padStart(5, '0')}.jpg`), type: 'jpeg', quality: 88 });
    }
    await browser.close();
    return;
  }

  const events = opt('events');
  if (events) {
    const { browser, page } = await open();
    fs.writeFileSync(events, JSON.stringify(await page.evaluate(() => ({ duration: window.DURATION, events: window.EVENTS_OUT })), null, 1));
    await browser.close();
    return;
  }

  const audio = opt('audio') ? ['-i', path.resolve(opt('audio'))] : ['-f', 'lavfi', '-i', 'anullsrc=r=48000:cl=stereo'];
  const out = path.resolve(opt('out', 'edio-film.mp4'));
  const fps = +opt('fps', 60), workers = +opt('workers', 4);
  const probe = await open();
  const n = Math.round(await probe.page.evaluate(() => window.DURATION) * fps);
  await probe.browser.close();
  const tmp = fs.mkdtempSync(path.join(path.dirname(out), '.promo-'));
  const first = Math.round(+opt('from', 0) * fps);   // --from 25.95 redraws only the end
  const per = Math.ceil((n - first) / workers);
  const segs = [];
  await Promise.all(Array.from({ length: workers }, async (_, w) => {
    const a = first + w * per, b = Math.min(n, a + per);
    if (a >= b) return;
    const seg = path.join(tmp, `seg${w}.mp4`);
    segs[w] = seg;
    const { browser, page } = await open();
    const ff = spawn('ffmpeg', ['-v', 'error', '-y', '-f', 'image2pipe', '-framerate', String(fps), '-c:v', 'mjpeg', '-i', '-',
      '-c:v', 'libx264', '-preset', 'slow', '-crf', String(opt('crf', 18)), '-profile:v', 'high', '-x264-params', 'aq-mode=3',
      '-pix_fmt', 'yuv420p', '-r', String(fps), seg], { stdio: ['pipe', 'inherit', 'inherit'] });
    for (let i = a; i < b; i++) {
      await page.evaluate(t => window.draw(t), i / fps);
      const buf = await page.screenshot({ type: 'jpeg', quality: 96 });
      if (!ff.stdin.write(buf)) await new Promise(r => ff.stdin.once('drain', r));
      if ((i - a) % 150 === 0) console.log(`worker ${w}: frame ${i - a}/${b - a}`);
    }
    ff.stdin.end();
    await new Promise((res, rej) => ff.on('close', c => (c === 0 ? res() : rej(new Error('ffmpeg exited ' + c)))));
    await browser.close();
  }));
  const list = path.join(tmp, 'list.txt');
  fs.writeFileSync(list, segs.filter(Boolean).map(s => `file '${s}'`).join('\n'));
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', list,
    ...audio, '-shortest',
    '-map', '0:v', '-map', '1:a', '-c:v', 'copy', '-c:a', 'aac', '-b:a', '256k', '-movflags', '+faststart', out]);
  fs.rmSync(tmp, { recursive: true, force: true });
  console.log('wrote', out, n, 'frames');
})();
