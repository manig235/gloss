// smoke.cjs가 Electron main 안에서 불러 쓰는 진행 스크립트. UI를 실제 클릭·입력으로 움직이고 화면을 찍는다.
const fs = require('node:fs');
const path = require('node:path');

module.exports = ({app, window}) => {
  const shots = process.env.GLOSS_SHOTS;
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const w = () => window();
  const js = code => w().webContents.executeJavaScript(code, true);
  async function waitFor(code, what, timeout = 30000) {
    const until = Date.now() + timeout;
    while (Date.now() < until) { try { if (await js(code)) return; } catch {} await sleep(150); }
    throw Error('기다리다 시간 초과: ' + what);
  }
  let n = 0;
  async function shot(name) {
    await sleep(350);
    const image = await w().webContents.capturePage();
    fs.writeFileSync(path.join(shots, `${String(++n).padStart(2, '0')}-${name}.png`), image.toPNG());
  }
  const clickText = (selector, text) => js(`(() => { const el = [...document.querySelectorAll(${JSON.stringify(selector)})].find(e => e.textContent.trim().includes(${JSON.stringify(text)})); if (!el) return false; el.click(); return true; })()`);
  async function click(selector, text) { await waitFor(`!![...document.querySelectorAll(${JSON.stringify(selector)})].find(e => e.textContent.trim().includes(${JSON.stringify(text)}))`, text); await clickText(selector, text); }
  // 문단 안 단어 span에 진짜 마우스 이벤트(누르기·끌기·떼기)를 보낸다.
  // [near]가 있으면 그 단어가 든 문단 안에서 찾는다(끌기는 한 문단 안에서만).
  async function center(word, near = null) {
    return js(`(() => {
      const scope = ${JSON.stringify(near)} ? [...document.querySelectorAll('.reader-paragraph')].find(p => [...p.querySelectorAll('.tok')].some(e => e.textContent === ${JSON.stringify(near)})) : document;
      const el = [...scope.querySelectorAll('.reader-paragraph .tok, .tok')].find(e => e.textContent === ${JSON.stringify(word)});
      if (!el) return null; el.scrollIntoView({block: 'center'}); const r = el.getBoundingClientRect();
      return {x: Math.round(r.left + r.width / 2), y: Math.round(r.top + r.height / 2)}; })()`);
  }
  const mouse = (type, p) => w().webContents.sendInputEvent({type, x: p.x, y: p.y, button: 'left', clickCount: 1});
  async function key(code) { for (const type of ['keyDown', 'char', 'keyUp']) w().webContents.sendInputEvent({type, keyCode: code}); }

  (async () => {
    try {
      w().setSize(1360, 900);
      w().show();
      await waitFor(`document.readyState === 'complete' && !!document.querySelector('.onboarding, .app')`, '첫 화면');
      await shot('onboarding');
      await click('button', '나중에 할게요');
      await waitFor(`!!document.querySelector('.home')`, '홈');
      await shot('home');

      await click('.article-row', '샘플 기사');
      await waitFor(`document.querySelectorAll('.reader-paragraph').length >= 6`, '본문');
      await sleep(6500); // 샘플 분석기: 문단마다 1.4초, 동시에 2개
      await shot('reader');

      let p = await center('mitigate');
      mouse('mouseDown', p); mouse('mouseUp', p);
      await waitFor(`!!document.querySelector('.word-panel') && document.querySelector('.word-lemma')?.textContent === 'mitigate' && [...document.querySelectorAll('.word-panel button')].some(b => b.textContent.includes('단어장에 추가'))`, '단어 팝업');
      await shot('word-popup');
      await click('.word-panel button', '단어장에 추가');
      await waitFor(`document.querySelector('.save-row')?.textContent.includes('단어장에 추가했어요')`, '추가됨');
      await waitFor(`!!document.querySelector('.sentence-explain')`, '문장 해설', 15000);
      await shot('word-added-with-explanation');

      const a = await center('collateral'), b = await center('damage', 'collateral');
      mouse('mouseDown', a); mouse('mouseMove', {x: Math.round((a.x + b.x) / 2), y: b.y}); mouse('mouseMove', b);
      await sleep(100);
      await shot('phrase-dragging');
      mouse('mouseUp', b);
      await waitFor(`/collateral damage/i.test(document.querySelector('.word-lemma')?.textContent || '') && !!document.querySelector('.meaning')`, '숙어 팝업');
      await shot('phrase-popup');

      await click('.nav-item', '단어장');
      await waitFor(`document.querySelectorAll('.vocab-row').length === 1`, '단어장 1개');
      await shot('vocab');

      await click('.nav-item', '복습');
      await waitFor(`!!document.querySelector('.slot')`, '복습 입력칸');
      await shot('review-question');
      await js(`document.querySelector('.slot').focus()`);
      w().webContents.insertText('mitigate');
      await waitFor(`document.querySelector('.slot').value === 'mitigate'`, '입력');
      await key('Enter');
      await waitFor(`!!document.querySelector('.verdict.good')`, '정답 판정');
      await shot('review-feedback');

      await click('.nav-item', '설정');
      await waitFor(`!!document.querySelector('.settings')`, '설정');
      await shot('settings');
      console.log('smoke: ok');
      app.exit(0);
    } catch (e) {
      console.error('smoke: ' + e.message);
      try { await shot('failure'); } catch {}
      app.exit(2);
    }
  })();
};
