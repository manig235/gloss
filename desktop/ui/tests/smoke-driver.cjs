// smoke.cjs가 Electron main 안에서 불러 쓰는 진행 스크립트. UI를 실제 클릭·입력으로 움직이고 화면을 찍는다.
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const {nativeImage, session} = require('electron');

// 앱 안 브라우저 점검용 가짜 기사 사이트(127.0.0.1, 이 PC 밖으로 나가지 않음).
const PARAS = [
  'The city council voted on Tuesday to expand late-night bus service across the northern districts, a decision that transit advocates had sought for nearly a decade.',
  'Officials said the new routes would begin running in March and would mitigate the long waits that shift workers have described as one of the biggest obstacles to getting home safely.',
  'The plan, which passed by a vote of nine to four, will be paid for in part by a modest increase in parking fees downtown, a measure that drew sharp criticism from several business groups.',
  'Opponents argued that the fee increase would inflict collateral damage on small shops that are still recovering, while supporters said the change was long overdue for residents without cars.',
  'Transit planners expect ridership on the expanded routes to rise steadily over the first year, and they intend to publish monthly figures so that the public can judge whether the service is working.',
  'The mayor, who championed the proposal during her campaign, called the vote a turning point and promised that further improvements to weekend service would follow before the end of next year.',
];
const page = (title, body) => `<!doctype html><html lang="en"><head><meta charset="utf-8"><title>${title}</title><meta property="og:type" content="article"><meta property="og:title" content="${title}"></head>
<body><header><nav><a href="/">Home</a> <a href="/world">World</a></nav></header><main><article><h1>${title}</h1><p class="byline">By Jane Doe</p>${body}</article></main><footer>Copyright Example News</footer></body></html>`;
function fakeSite() {
  const server = http.createServer((req, res) => {
    const send = html => { res.writeHead(200, {'content-type': 'text/html; charset=utf-8'}); res.end(html); };
    const url = new URL(req.url, 'http://127.0.0.1');
    if (url.pathname === '/news/2026/11/30/council-buses') {
      // "가져오는 중" 화면을 찍을 수 있게 조금 늦게 준다.
      setTimeout(() => send(page('Council votes to expand late-night buses', PARAS.map(p => `<p>${p}</p>`).join(''))), 1500);
    } else if (url.pathname === '/premium/story') {
      // 구독 벽: 쿠키(로그인)가 있으면 전체 기사.
      const subscribed = /(^|;\s*)sub=1/.test(req.headers.cookie || '');
      if (subscribed) send(page('Members-only: How the river was cleaned', PARAS.map(p => `<p>${p.replace('bus', 'boat')}</p>`).join('')));
      else send(page('Members-only: How the river was cleaned', `<p>${PARAS[0]}</p><div class="paywall" style="position:fixed;bottom:0;left:0;right:0;height:200px;background:#fff">Subscribe to continue reading. Already a subscriber? Log in.</div>`));
    } else { res.writeHead(404); res.end('not found'); }
  });
  return new Promise(r => server.listen(0, '127.0.0.1', () => r(server)));
}

module.exports = ({app, window, browser, receiveLinks}) => {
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
  // 앱 안 브라우저 창(도구 막대 + 사이트)을 한 장으로.
  async function shotBrowser(name) {
    await sleep(500);
    const cur = browser.current(); if (!cur) throw Error('브라우저 창이 없어요');
    const a = await cur.bar.webContents.capturePage(), b = await cur.site.webContents.capturePage();
    const sa = a.getSize(), sb = b.getSize();
    let image = b;
    if (sa.width === sb.width) image = nativeImage.createFromBitmap(Buffer.concat([a.toBitmap(), b.toBitmap()]), {width: sa.width, height: sa.height + sb.height});
    fs.writeFileSync(path.join(shots, `${String(++n).padStart(2, '0')}-${name}.png`), image.toPNG());
  }
  async function waitBrowser(test, what, timeout = 30000) {
    const until = Date.now() + timeout;
    while (Date.now() < until) { const st = browser.snapshot(); if (test(st)) return st; await sleep(150); }
    throw Error('기다리다 시간 초과: ' + what + ' ' + JSON.stringify(browser.snapshot()));
  }
  async function typeInto(selector, text) {
    await waitFor(`!!document.querySelector(${JSON.stringify(selector)})`, selector);
    await js(`document.querySelector(${JSON.stringify(selector)}).focus()`);
    w().webContents.insertText(text);
    await waitFor(`document.querySelector(${JSON.stringify(selector)}).value === ${JSON.stringify(text)}`, '입력 ' + selector);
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
      // 첫 실행: 환영 → 매체 → 주제 → 로그인(PC는 알림 단계 없음).
      await click('button', '시작하기');
      await waitFor(`document.querySelectorAll('.source-tile').length >= 10`, '매체 격자');
      await click('.source-tile', 'Guardian');
      await click('.source-tile', 'BBC');
      await click('.source-tile', 'NYT');
      await waitFor(`document.querySelector('.source-note')?.textContent.includes('nytimes.com/passes')`, 'NYT 안내');
      await sleep(2500); // 파비콘(네트워크가 되면)
      await shot('onboarding-sources');
      await click('button', '3곳 선택');
      await click('.topic-chips button', '세계');
      await click('.topic-chips button', '기술');
      await waitFor(`[...document.querySelectorAll('.topic-chips button')].filter(b => b.getAttribute('aria-pressed') === 'true').length === 2`, '주제 2개');
      await shot('onboarding-topics');
      await click('button', '다음');
      await waitFor(`!!document.querySelector('.account-card')`, '로그인 단계');
      await shot('onboarding-login');
      await click('button', '나중에 할게요');
      await waitFor(`!!document.querySelector('.home')`, '홈');
      // 어려운 단어 자동 추가는 아래 "직접 추가" 흐름(단어장 1개)이 끝난 뒤 따로 켜서 본다.
      await js(`window.gloss.call('settings.set', {settings: {autoAdd: false}})`);
      // 오늘의 기사: 네트워크가 되면 실제 RSS, 아니면 "가져오지 못했어요".
      await waitFor(`!!document.querySelector('.featured-card:not(.skeleton), .empty-card')`, '오늘의 기사', 60000);
      await sleep(1500);
      await shot('home');
      const live = await js(`!!document.querySelector('.featured-card:not(.skeleton)')`);
      console.log('smoke: 오늘의 기사 ' + (live ? await js(`document.querySelector('.featured-title').textContent`) : '(네트워크 없음)'));
      // GLOSS_SMOKE_LIVE=1: 오늘의 기사 중 무료 매체(Guardian·BBC) 기사를 실제로 열어 본문을 가져온다(네트워크).
      if (live && process.env.GLOSS_SMOKE_LIVE === '1') {
        const picked = await js(`(() => { const el = [...document.querySelectorAll('.featured-card, .pick-row')].find(e => /Guardian|BBC/.test(e.querySelector('.featured-meta, .pick-meta')?.textContent || '')); if (!el) return null; const t = el.querySelector('.featured-title, .pick-title').textContent; el.click(); return t; })()`);
        if (picked) {
          console.log('smoke: 실제 기사 열기 ' + picked);
          await waitFor(`!!document.querySelector('.reader-title') && document.querySelectorAll('.reader-paragraph').length >= 3`, '실제 기사 읽기', 60000);
          await sleep(1500);
          console.log('smoke: 실제 기사 문단 ' + await js(`document.querySelectorAll('.reader-paragraph').length`) + '개, 제목 ' + await js(`document.querySelector('.reader-title').textContent`));
          await shot('live-article-reader');
          await click('.nav-item', '홈');
          await waitFor(`!!document.querySelector('.featured-card:not(.skeleton), .empty-card')`, '홈으로', 60000);
        }
        // 매체 홈 둘러보기(BBC) → 기사 하나로 이동 → "이 기사 읽기".
        await click('.source-chip', 'BBC');
        await waitBrowser(st => st.phase === 'browse' && st.reason === 'MANUAL' && !st.loading, 'BBC 홈', 60000);
        browser.current().win.setSize(1120, 760);
        await shotBrowser('live-browse-home');
        const href = await browser.current().site.webContents.executeJavaScript(`(() => { const a = [...document.querySelectorAll('a[href*="/news/articles/"]')][0]; if (!a) return null; a.click(); return a.href; })()`);
        console.log('smoke: BBC 홈에서 고른 기사 ' + href);
        if (href) {
          await sleep(1000);
          await waitBrowser(st => !st.loading, 'BBC 기사 불러오기', 60000);
          await sleep(1500);
          browser.control('browser', 'extract');
          await waitFor(`!!document.querySelector('.reader-title') && document.querySelectorAll('.reader-paragraph').length >= 3`, 'BBC 기사 읽기', 60000);
          console.log('smoke: 직접 고른 기사 문단 ' + await js(`document.querySelectorAll('.reader-paragraph').length`) + '개');
          await shot('live-browse-reader');
        } else browser.control('browser', 'close');
        await click('.nav-item', '홈');
        await waitFor(`!!document.querySelector('.featured-card:not(.skeleton), .empty-card')`, '홈으로', 60000);
      }

      // 링크 붙여넣기 → 앱 안 브라우저(숨김)에서 본문 추출 → 저장 → 읽기 화면.
      const site = await fakeSite();
      const base = `http://127.0.0.1:${site.address().port}`;
      await typeInto('.url-form input', `Read this ${base}/news/2026/11/30/council-buses?utm_source=x`);
      await click('.url-form button', '열기');
      await waitFor(`document.querySelector('.opening-card')?.textContent.includes('기사를 가져오는 중')`, '가져오는 중');
      await shot('article-fetching');
      await waitFor(`document.querySelector('.reader-title')?.textContent.includes('Council votes')`, '가져온 기사 읽기', 40000);
      await waitFor(`document.querySelectorAll('.reader-paragraph').length === 6`, '문단 6개');
      await sleep(1200);
      await shot('article-reader');
      if (browser.current()) throw Error('저장 뒤에도 브라우저 창이 남았어요');

      // 구독 벽 기사: 창을 보여 주고 → (로그인 = 쿠키) → 본문 가져오기 → 읽기 화면.
      await click('.nav-item', '홈');
      await typeInto('.url-form input', `${base}/premium/story`);
      await click('.url-form button', '열기');
      await waitBrowser(st => st.phase === 'browse' && st.reason === 'PAYWALL', '구독 벽 창');
      browser.current().win.setSize(1120, 760); // headless 창은 처음 크기를 무시한다
      await waitFor(`document.querySelector('.opening-card')?.textContent.includes('브라우저 창에서')`, '앱 화면 안내');
      await shot('article-paywall-app');
      await shotBrowser('article-paywall-browser');
      await browser.current().site.webContents.executeJavaScript(`document.cookie = 'sub=1; max-age=86400; path=/'`);
      browser.control('browser', 'reload');
      await sleep(1500);
      browser.control('browser', 'extract');
      await waitFor(`document.querySelector('.reader-title')?.textContent.includes('Members-only')`, '구독 기사 읽기', 40000);
      const cookies = await session.fromPartition('persist:source-web').cookies.get({name: 'sub'});
      if (!cookies.length) throw Error('브라우저 로그인(쿠키)이 남지 않았어요');
      await shot('article-paywall-reader');
      // 이미 저장한 기사는 브라우저 없이 바로 연다.
      await click('.nav-item', '홈');
      await typeInto('.url-form input', `${base}/news/2026/11/30/council-buses`);
      await click('.url-form button', '열기');
      await waitFor(`document.querySelector('.reader-title')?.textContent.includes('Council votes')`, '저장한 기사 바로');
      // 브라우저 확장 "이 기사 Gloss로 열기"(gloss://open): 확인 창 → 열기 → 붙여 넣은 링크와 같은 길(저장한 기사는 바로).
      await click('.nav-item', '단어장');
      receiveLinks([`gloss://open?url=${encodeURIComponent(`${base}/news/2026/11/30/council-buses`)}`]);
      await waitFor(`!!document.querySelector('.inbound-url')`, '기사 링크 확인 창');
      await shot('inbound-open');
      await click('.button-row button', '열기');
      await waitFor(`document.querySelector('.reader-title')?.textContent.includes('Council votes')`, '보낸 기사 열기');
      // 이상한 링크는 받지 않는다(창 없음).
      receiveLinks(['gloss://open?url=' + encodeURIComponent('javascript:alert(1)'), 'gloss://evil']);
      await sleep(300);
      if (await js(`!!document.querySelector('.inbound-url, .inbound-preview')`)) throw Error('이상한 링크에 확인 창이 떴어요');
      site.close();
      await click('.nav-item', '홈');
      await waitFor(`document.querySelectorAll('.article-row').length >= 3`, '읽은 기사 목록');
      await js(`document.querySelector('.page.home').scrollTop = 99999`);
      await shot('home-after-articles');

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

      // 단어 팝업 위에 뜻 창(gloss://text)이 떠 있을 때 Esc: 뜻 창만 닫히고 단어 팝업은 그대로. 한 번 더 누르면 팝업도 닫힌다.
      const esc = () => { for (const type of ['keyDown', 'keyUp']) w().webContents.sendInputEvent({type, keyCode: 'Escape'}); };
      receiveLinks(['gloss://text?t=' + encodeURIComponent('mitigate')]);
      await waitFor(`!!document.querySelector('.quick-meaning .dict-main') && !!document.querySelector('.word-panel')`, '단어 팝업 위 뜻 창');
      await shot('quick-over-reader');
      esc();
      await waitFor(`!document.querySelector('.quick-meaning')`, 'Esc로 뜻 창 닫기');
      await sleep(600);
      if (!await js(`!!document.querySelector('.word-panel')`)) throw Error('Esc가 뜻 창과 함께 단어 팝업도 닫았어요');
      esc();
      await waitFor(`!document.querySelector('.word-panel')`, 'Esc로 단어 팝업 닫기');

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

      // 어려운 단어 자동 추가: 켜고 샘플 기사를 잠시 읽으면(문단이 4초 넘게 보임) 단어장에 저절로 들어가고, 처음 한 번 안내가 뜬다.
      await js(`window.gloss.call('settings.set', {settings: {autoAdd: true}})`);
      await click('.nav-item', '홈');
      await click('.article-row', 'As Seas Rise'); // 한 번 연 샘플 기사는 제목으로 목록에 있다
      await waitFor(`document.querySelectorAll('.reader-paragraph').length >= 6`, '본문(자동 추가)');
      await waitFor(`!!document.querySelector('.reader-tip')`, '자동 추가 안내', 20000);
      await shot('reader-auto-added');
      await click('.nav-item', '단어장');
      await waitFor(`document.querySelectorAll('.vocab-row').length >= 2`, '단어장(직접 + 자동)');
      await shot('vocab-auto-added');

      // 복습 "알아요"(셸 허용 목록을 거쳐): 단어장에서 빠지고, 되돌리면 돌아온다.
      const vocabCount = `window.gloss.call('vocab.list').then(l => l.length)`;
      const before = await js(vocabCount);
      await click('.nav-item', '복습');
      await waitFor(`!!document.querySelector('.slot')`, '복습 입력칸(알아요)');
      await click('button', '알아요');
      await waitFor(`!!document.querySelector('.known-notice')`, '알아요 안내');
      await shot('review-known');
      await waitFor(`${vocabCount}.then(n => n === ${before} - 1)`, '알아요로 빠짐');
      await click('.known-notice button', '되돌리기');
      await waitFor(`${vocabCount}.then(n => n === ${before})`, '되돌리기');

      // 브라우저 확장 "선택한 글 Gloss로 분석"으로 단어·짧은 구(4단어까지): 확인 창 없이 뜻 창. 사전 뜻은 바로, 단어장에는 눌러야 넣는다.
      // 추가·빼기·다시 시도·닫기는 화면 → 셸 허용 목록 → 백엔드(quick.*)를 실제로 거친다. 로그인 전이라 AI 자리에는
      // "로그인 필요"(Codex 있음) 또는 "실행할 수 없어요"(Codex 없는 개발 PC) 안내.
      const quickBefore = await js(vocabCount);
      const quickNoError = async what => { if (await js(`!!document.querySelector('.quick-meaning [role="alert"]')`)) throw Error(what + ': ' + await js(`document.querySelector('.quick-meaning [role="alert"]').textContent`)); };
      receiveLinks(['gloss://text?t=' + encodeURIComponent('“eroded,”')]);
      await waitFor(`document.querySelector('.quick-meaning .word-lemma')?.textContent === 'erode' && !!document.querySelector('.quick-meaning .dict-main') && document.querySelector('.quick-meaning .word-form')?.textContent.includes('eroded')`, '뜻 창(사전 뜻·원형)');
      if (await js(`!!document.querySelector('.inbound-preview')`)) throw Error('짧은 글에 확인 창이 떴어요');
      await waitFor(`/로그인|실행할 수 없어요/.test(document.querySelector('.quick-meaning').textContent)`, '뜻 창 AI 안내');
      await shot('quick-meaning');
      if (await js(vocabCount) !== quickBefore) throw Error('뜻 창이 단어장에 저절로 넣었어요');
      await click('.quick-meaning button', '단어장에 추가');
      await waitFor(`document.querySelector('.quick-meaning .save-row')?.textContent.includes('단어장에 추가했어요')`, '뜻 창 추가됨');
      await waitFor(`${vocabCount}.then(n => n === ${quickBefore} + 1)`, '단어장 +1');
      await shot('quick-meaning-added');
      await clickExact('.quick-meaning button', '빼기');
      await waitFor(`${vocabCount}.then(n => n === ${quickBefore})`, '뜻 창 빼기');
      await click('.quick-meaning button', '단어장에 추가');
      await waitFor(`${vocabCount}.then(n => n === ${quickBefore} + 1)`, '뜻 창 다시 추가');
      if (await js(`[...document.querySelectorAll('.quick-meaning button')].some(b => b.textContent.includes('다시 시도'))`)) {
        await click('.quick-meaning button', '다시 시도');
        await sleep(600);
        await waitFor(`/실행할 수 없어요/.test(document.querySelector('.quick-meaning').textContent)`, '다시 시도 뒤 안내');
      }
      await quickNoError('뜻 창 요청');
      await clickExact('.quick-actions button', '닫기');
      await waitFor(`!document.querySelector('.quick-meaning')`, '뜻 창 닫기');
      // 단어장: 기사·글 없이 넣은 카드는 문장 줄(단어 한 번 더) 대신 보낸 형태와 "보낸 단어".
      await click('.nav-item', '단어장');
      const quickRow = `[...document.querySelectorAll('.vocab-row')].find(r => r.querySelector('.vocab-word strong')?.textContent === 'erode')`;
      await waitFor(`!!${quickRow} && ${quickRow}.textContent.includes('보낸 단어') && ${quickRow}.textContent.includes('보낸 형태: eroded') && !${quickRow}.querySelector('.vocab-sentence')`, '단어장의 보낸 단어');
      await js(`${quickRow}.scrollIntoView({block: 'center'})`);
      await shot('vocab-quick-card');
      // 이미 단어장에 있는 단어: "단어장에 있어요 · 빼기". 그 사이 긴 글이 오면 뜻 창은 닫고 지금처럼 확인 창.
      receiveLinks(['gloss://text?t=' + encodeURIComponent('erode')]);
      await waitFor(`document.querySelector('.quick-meaning .save-row')?.textContent.includes('단어장에 있어요') && [...document.querySelectorAll('.quick-meaning button')].some(b => b.textContent.trim() === '빼기')`, '단어장에 있는 단어');
      await shot('quick-meaning-existing');

      // 문장 이상(gloss://text): 받은 글을 먼저 보여 주고, 누르면 읽기 화면(보낸 글).
      receiveLinks(['gloss://text?t=' + encodeURIComponent('Officials ruled out a ceasefire.\n\nThe strikes caused collateral damage, and officials said the damage was limited.')]);
      await waitFor(`!!document.querySelector('.inbound-preview') && !document.querySelector('.quick-meaning')`, '보낸 글 확인 창');
      await shot('inbound-text');
      await click('.button-row button', 'Gloss로 읽기');
      await waitFor(`document.querySelector('.reader-source')?.textContent.includes('보낸 글') && document.querySelectorAll('.reader-paragraph').length === 2 && !document.querySelector('.reader-source-link')`, '보낸 글 읽기');
      await shot('inbound-reader');

      await books();

      await click('.nav-item', '설정');
      await waitFor(`!!document.querySelector('.settings')`, '설정');
      await shot('settings');
      // 설정: 단어장(어려운 단어 자동 추가·하루 새 단어). 화면에서 10개로 바꾸면 저장된다.
      const vocabSection = `[...document.querySelectorAll('.settings-section')].find(s => s.querySelector('h2')?.textContent === '단어장')`;
      await waitFor(`!!${vocabSection}`, '단어장 설정');
      await js(`${vocabSection}.scrollIntoView({block: 'center'})`);
      await js(`[...${vocabSection}.querySelectorAll('button, [role=radio], [role=tab]')].find(b => b.textContent.trim() === '10개').click()`);
      await waitFor(`window.gloss.call('app.state').then(s => s.settings.newPerDay === 10)`, '하루 새 단어 저장');
      await shot('settings-vocab');
      // 설정: 매체별 주제 덮어쓰기(BBC만 따로).
      const bbcRow = `[...document.querySelectorAll('.override-row')].find(r => r.textContent.includes('BBC'))`;
      await waitFor(`document.querySelectorAll('.override-row').length === 3`, '매체별 주제');
      await js(`${bbcRow}.querySelector('[role=switch], button').click()`);
      await waitFor(`${bbcRow}.querySelectorAll('.topic-chips button').length > 0`, 'BBC 주제 칩');
      await js(`[...${bbcRow}.querySelectorAll('.topic-chips button')].find(b => b.textContent === '세계').click()`);
      await waitFor(`${bbcRow}.textContent.includes('이 매체만 따로') && [...${bbcRow}.querySelectorAll('.topic-chips button')].filter(b => b.getAttribute('aria-pressed') === 'true').length === 1`, '덮어쓰기');
      await js(`${bbcRow}.scrollIntoView({block: 'center'})`);
      await shot('settings-articles');
      console.log('smoke: ok');
      app.exit(0);
    } catch (e) {
      console.error('smoke: ' + e.message);
      try { await shot('failure'); } catch {}
      app.exit(2);
    }
  })();
};
