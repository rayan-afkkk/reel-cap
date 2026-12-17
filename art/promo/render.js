// Renders index.html to an MP4, frame by frame (needs Playwright with Chromium, and ffmpeg).
//   node art/promo/render.js --out edio-promo.mp4 [--fps 60] [--workers 4]
//   node art/promo/render.js --stills 1.5,4,9.2 --out stills/      (a few frames as JPEGs, to check the layout)
// The video has a silent sound track: no music, no sound, but some apps expect a track.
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

  const out = path.resolve(opt('out', 'edio-promo.mp4'));
  const fps = +opt('fps', 60), workers = +opt('workers', 4);
  const probe = await open();
  const n = Math.round(await probe.page.evaluate(() => window.DURATION) * fps);
  await probe.browser.close();
  const tmp = fs.mkdtempSync(path.join(path.dirname(out), '.promo-'));
  const per = Math.ceil(n / workers);
  const segs = [];
  await Promise.all(Array.from({ length: workers }, async (_, w) => {
    const a = w * per, b = Math.min(n, a + per);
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
    '-f', 'lavfi', '-i', 'anullsrc=r=48000:cl=stereo', '-shortest',
    '-map', '0:v', '-map', '1:a', '-c:v', 'copy', '-c:a', 'aac', '-b:a', '64k', '-movflags', '+faststart', out]);
  fs.rmSync(tmp, { recursive: true, force: true });
  console.log('wrote', out, n, 'frames');
})();
