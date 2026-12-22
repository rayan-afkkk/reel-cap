// node art/social/render.js <out folder>   -> edio-post-1.jpg ... (1080 x 1350, drawn at 2x and scaled down)
const { chromium } = require('playwright'), path = require('path'), fs = require('fs'), { execFileSync } = require('child_process');
(async () => {
  const out = path.resolve(process.argv[2] || 'post'); fs.mkdirSync(out, { recursive: true });
  const b = await chromium.launch();
  const make = async i => {
    const p = await b.newPage({ viewport: { width: 1080, height: 1350 }, deviceScaleFactor: 2 });
    await p.goto('file://' + path.join(__dirname, '../film/index.html')); await p.evaluate(() => window.ready);
    await p.addScriptTag({ path: path.join(__dirname, 'slides.js') });
    const n = await p.evaluate(() => SLIDES.length); if (i >= n) return p.close();
    await p.evaluate(i => slide(i), i); await p.evaluate(() => Promise.all([...document.images].map(m => m.decode().catch(() => {}))));
    const png = path.join(out, `s${i + 1}.png`); await p.screenshot({ path: png }); await p.close();
    execFileSync('ffmpeg', ['-v', 'error', '-y', '-i', png, '-vf', 'scale=1080:1350:flags=lanczos', '-q:v', '1', '-qmin', '1', '-pix_fmt', 'yuvj444p', path.join(out, `edio-post-${i + 1}.jpg`)]); fs.unlinkSync(png);
  };
  await Promise.all([0, 1, 2, 3, 4, 5].map(make)); await b.close();
})();
