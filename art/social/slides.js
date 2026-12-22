// Instagram slides (1080 x 1350), built from the product film's scenes. Runs inside art/film/index.html.
document.head.insertAdjacentHTML('beforeend', `<style>html,body{height:1350px}.scene{bottom:auto;height:1920px;overflow:visible}
#post{position:absolute;inset:0;z-index:50}.t{position:absolute;font-weight:600;letter-spacing:-.055em;line-height:.96;white-space:nowrap}
.s{position:absolute;font-weight:500;letter-spacing:-.025em;line-height:1.25}</style>`);
const post = el('', document.body); post.id = 'post';
// A film scene at time t, moved and scaled into the slide, without its own headline.
const film = (t, bg, x, y, s, o = {}) => { draw(t); document.body.style.background = bg; const r = scenes.filter(q => t >= q.a && t < q.b).pop().r;
  scenes.forEach(q => { if (q.r !== r) q.r.style.display = 'none' }); r.style.background = 'none'; r.style.transformOrigin = '0 0'; r.style.transform = `translate(${x}px,${y}px) scale(${s})`;
  r.querySelectorAll('.h,.fine').forEach(h => h.style.display = 'none'); if (o.hide) r.children[o.hide - 1].style.display = 'none'; return r };
const clear = () => { scenes.forEach(q => q.r.style.display = 'none'); post.innerHTML = '' };
const T = (x, y, size, html, color = '#fff', css = '') => el('t', post, html, `left:${x}px;top:${y}px;font-size:${size}px;color:${color};${css}`);
const S = (x, y, size, html, color, css = '') => el('s', post, html, `left:${x}px;top:${y}px;font-size:${size}px;color:${color};${css}`);
const ORANGE = 'radial-gradient(1200px 1200px at 34% 22%,#FF5A36,#E5361A)';
window.SLIDES = [
  () => { film(4.9, ORANGE, 0, 0, 1, { hide: 1 }); const ph = scenes[1].r.querySelector('.phone');
    ph.style.transform = 'translate3d(236px,356px,0) rotateX(7deg) rotateY(-24deg) rotateZ(9deg) scale(.98)';
    T(76, 92, 232, 'Just<br>talk.'); S(84, 588, 50, 'Edio does<br>the edit.', '#fff', 'font-weight:600;letter-spacing:-.04em;line-height:1.1') },
  () => { film(6.33, '#000', -30, -262, 1.02, { hide: 1 }); T(76, 84, 148, 'Pauses? <span style="color:#FF5A36">Gone.</span>') },
  () => { document.body.style.background = '#000'; T(76, 84, 132, '19 caption looks.', '#fff', 'letter-spacing:-.06em');
    [['p0', '50% 30%', '<span style="color:#FF6B45">EVERY</span> WORD', '400 74px Anton', 'color:#fff;-webkit-text-stroke:11px #111;paint-order:stroke fill'],
     ['p1', '44% 34%', 'ON <span style="color:#FFD53D">TIME</span>', '400 82px Anton', 'color:#fff;-webkit-text-stroke:11px #111;paint-order:stroke fill'],
     ['p2', '50% 24%', 'PICK A <span style="background:#FFD53D;color:#111;border-radius:12px;padding:0 12px">LOOK</span>', '400 54px Montserrat', 'color:#fff;letter-spacing:-.03em'],
     ['p3', '50% 40%', 'MAKE IT <span style="color:#3CC8FF;text-shadow:0 0 16px #3CC8FF,0 0 40px #3CC8FFaa">YOURS</span>', '400 50px Poppins', 'color:#fff;letter-spacing:-.03em']]
    .forEach(([p, pos, html, f, css], i) => { const c = el('a card', post, `<img class="cover" src="img/${p}.jpg" style="object-position:${pos}"><div class="a" style="inset:auto 0 0;height:260px;background:linear-gradient(transparent,rgba(0,0,0,.55))"></div>`, `left:${76 + i % 2 * 474}px;top:${270 + (i >> 1) * 510}px;width:454px;height:490px`); el('cap', c, html, `bottom:52px;font:${f};${css}`) }) },
  () => { film(17.4, 'radial-gradient(1000px 800px at 50% 62%,#fff,#F1F1F4)', -42, -120, 1.0, { hide: 1 }); T(76, 84, 132, 'Every layer.', '#111114'); T(76, 212, 132, 'Done for you.', '#111114') },
  () => { film(26.05, '#000', -14, -192, .98, { hide: 1 }); T(76, 84, 132, 'Want a change?', '#fff', 'letter-spacing:-.06em'); T(76, 212, 132, 'Just ask.', '#FF5A36'); S(80, 362, 30, 'AI chat is part of Pro + AI.', '#A9A9B0') },
  () => { film(34, ORANGE, 140, -168, .74, { hide: 1 }); scenes[7].r.querySelectorAll('.h').forEach(h => h.style.display = 'none');
    S(0, 826, 62, '3 free videos every week.<br>No watermark.', '#fff', 'width:1080px;text-align:center;font-weight:600;letter-spacing:-.045em;line-height:1.16');
    el('a', post, 'Coming soon to Android', 'left:50%;top:1054px;transform:translateX(-50%);background:#fff;color:#111114;border-radius:99px;padding:28px 52px;font-size:42px;font-weight:600;letter-spacing:-.035em;white-space:nowrap') },
];
window.slide = i => { clear(); SLIDES[i]() };
