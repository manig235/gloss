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
  // 글자가 정확히 같은 요소 누르기(‘책’처럼 다른 문구에도 들어가는 짧은 글자).
  async function clickExact(selector, text) {
    const code = `[...document.querySelectorAll(${JSON.stringify(selector)})].find(e => e.textContent.trim() === ${JSON.stringify(text)})`;
    await waitFor(`!!${code}`, text);
    await js(`${code}.click()`);
  }
  /** 읽기 화면의 보이는 단어 하나를 눌러 단어장에 추가한다. */
  async function tapAndAdd(word) {
    const p = await center(word);
    if (!p) throw Error('단어 없음: ' + word);
    mouse('mouseDown', p); mouse('mouseUp', p);
    await waitFor(`[...document.querySelectorAll('.word-panel button')].some(b => b.textContent.includes('단어장에 추가'))`, word + ' 팝업');
    await click('.word-panel button', '단어장에 추가');
    await waitFor(`document.querySelector('.save-row')?.textContent.includes('단어장에 추가했어요')`, word + ' 추가됨');
  }

  /**
   * 책: [책] 탭 → (네트워크) Winnie-the-Pooh 실제 받기 → 상세·목차 → 읽기(단어 추가·모드 메뉴·한번에 읽기)
   * → 성경 권 격자 → 장 격자 → 창세기 1장(절 번호·각주) → 각주 → 다른 구절 → 시편 23편(시 들여쓰기) → 단어장 "책에서 보기".
   * GLOSS_SMOKE_OFFLINE=1이면 소설 받기는 건너뛴다.
   */
  async function books() {
    await click('.nav-item', '홈');
    await clickExact('.home [role="radio"], .home button', '책');
    await waitFor(`!!document.querySelector('.books-tab .shelf-row')`, '서재');
    await shot('books-tab');

    if (process.env.GLOSS_SMOKE_OFFLINE !== '1') {
      const pooh = `[...document.querySelectorAll('.shelf-row')].find(r => r.textContent.includes('Winnie-the-Pooh'))`;
      await js(`[...${pooh}.querySelectorAll('button')].find(b => b.textContent.trim() === '받기').click()`);
      await waitFor(`/받는 중|넣는 중|단어/.test(${pooh}?.textContent || '')`, '받기 시작');
      await shot('books-downloading');
      await waitFor(`/[0-9,]+단어/.test(${pooh}?.textContent || '')`, 'Winnie-the-Pooh 받기 끝', 180000);
      await shot('books-downloaded');
      await js(`${pooh}.querySelector('.shelf-main').click()`);
      await waitFor(`document.querySelectorAll('.toc-row').length >= 10`, '목차');
      await shot('book-detail');
      await click('.book-actions button', '처음부터 읽기');
      await waitFor(`!!document.querySelector('.book-header') && document.querySelectorAll('.reader-paragraph').length >= 5`, '책 본문');
      await sleep(2500);
      await shot('book-reader');
      // 머리말(장 0)의 끝 → "다음 장" → 1장.
      await js(`document.querySelector('.reader-scroll').scrollTop = 1e9`);
      await click('.book-nav button', '다음 장');
      await waitFor(`!!document.querySelector('.chapter-head-title') && /Introduced/.test(document.querySelector('.reader-source').textContent)`, '1장');
      await sleep(1500);
      await shot('book-chapter-1');
      await tapAndAdd('downstairs');
      await shot('book-word-added');
      await js(`document.querySelector('[aria-label="닫기"]')?.click()`);
      await js(`document.querySelector('[aria-label="읽기 메뉴"]').click()`);
      await waitFor(`[...document.querySelectorAll('[role="menuitemradio"], [role="option"], li, div')].some(e => e.textContent.trim().startsWith('한번에 읽기'))`, '읽기 메뉴');
      await shot('book-menu');
      await clickText('[role="menuitemradio"], [role="option"], [role="menuitem"], li', '한번에 읽기');
      // 한번에 읽기: 앞 장(머리말)이 위에 붙어도 보던 1장 자리에 머문다.
      await waitFor(`document.querySelectorAll('.chapter-head').length >= 2`, '한번에 읽기');
      await sleep(1200);
      await waitFor(`/Introduced/.test(document.querySelector('.reader-source').textContent) && !document.querySelector('[role="menu"]')`, '한번에 읽기에서 같은 자리');
      await sleep(800);
      await shot('book-continuous');
    }

    // 성경
    await click('.nav-item', '홈');
    await waitFor(`!!document.querySelector('.bible-entry')`, '성경 입구');
    await js(`document.querySelector('.bible-entry').click()`);
    await waitFor(`document.querySelectorAll('.bible-cell').length === 39`, '구약 39권');
    await shot('bible-home');
    await clickText('.bible-cell', 'Genesis');
    await waitFor(`document.querySelectorAll('.chapter-cell').length === 50`, '창세기 50장');
    await shot('bible-book');
    await click('.bible-book button', '1장부터 읽기');
    await waitFor(`document.querySelectorAll('.verse-num').length > 10 && document.querySelectorAll('.note-mark').length > 0`, '창세기 1장 절·각주');
    await sleep(2500);
    await shot('bible-reader');
    await js(`document.querySelector('.note-mark').scrollIntoView({block: 'center'})`);
    await sleep(200);
    await js(`document.querySelector('.note-mark').click()`);
    await waitFor(`!!document.querySelector('.note-panel .note-ref')`, '각주');
    await shot('bible-note');
    await tapAndAdd('beginning');
    await js(`document.querySelector('.word-panel [aria-label="닫기"]')?.click()`);
    await js(`document.querySelector('.note-mark').click()`);
    await waitFor(`!!document.querySelector('.note-panel .note-ref')`, '각주 다시');
    await js(`document.querySelector('.note-panel .note-ref').click()`);
    await waitFor(`/2 Corinthians 4/.test(document.querySelector('.reader-source')?.textContent || '')`, '고린도후서 4장');
    await sleep(1200);
    await shot('bible-ref');
    // 시편 23편(시 줄 들여쓰기).
    await click('.nav-item', '홈');
    await waitFor(`!!document.querySelector('.bible-entry')`, '성경 입구');
    await js(`document.querySelector('.bible-entry').click()`);
    await waitFor(`document.querySelectorAll('.bible-cell').length > 0`, '성경 첫 화면');
    await clickText('[role="radio"], button', '구약 39권');
    await clickText('.bible-cell', 'Psalms');
    await waitFor(`document.querySelectorAll('.chapter-cell').length === 150`, '시편 150편');
    await clickExact('.chapter-cell', '23');
    await waitFor(`document.querySelectorAll('.poem-line').length > 5`, '시편 23편');
    await sleep(1500);
    await shot('bible-psalm-23');

    // 단어장: 책 카드 → 그 자리.
    await click('.nav-item', '단어장');
    await waitFor(`[...document.querySelectorAll('.vocab-row')].some(r => r.textContent.includes('Genesis 1:1'))`, '책 카드');
    await shot('vocab-books');
    await js(`[...document.querySelectorAll('.vocab-row')].find(r => r.textContent.includes('Genesis 1:1')).querySelector('.small-link').click()`);
    await waitFor(`/Genesis 1/.test(document.querySelector('.reader-source')?.textContent || '') && document.querySelectorAll('.verse-num').length > 0`, '카드에서 창세기 1장');
    await sleep(800);
    await shot('vocab-open-book');
    // 홈 [책] 탭: 이어 읽기 카드(마지막에 연 책 = 창세기).
    await click('.nav-item', '홈');
    await waitFor(`/Genesis/.test(document.querySelector('.continue-card')?.textContent || '')`, '이어 읽기 카드');
    await shot('books-continue');
  }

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

      await books();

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
