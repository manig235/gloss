// 앱 안 브라우저: 기사 로그인과 본문 가져오기에만 쓴다(안드로이드 ArticleLoadScreen의 PC판).
// - 매체마다 영구 partition(persist:source-<id>)이라 한 번 로그인하면 다음 기사부터 바로 열린다. 앱 화면 세션과는 따로.
// - 처음엔 창을 숨긴 채 기사를 열어 Readability로 본문을 뽑는다(앱 화면에는 "가져오는 중"). 유료 벽·기사 아님이면 창을 보여 준다.
// - 창 = BaseWindow + 위 도구 막대(동봉한 dist/browser.html, 네트워크 없음) + 아래 사이트. 사용자가 입력한 값은 읽지 않는다.
const {BaseWindow, WebContentsView, ipcMain, session, shell} = require('electron');
const path = require('node:path');
const {pathToFileURL} = require('node:url');

const BAR_HEIGHT = 64;
const SOURCE_ID = /^[a-z0-9-]{1,40}$/;

/** 같은 기사인지(호스트+경로, www·끝 슬래시 무시). 공유 코드 ArticleUrl.sameArticle과 같은 규칙. */
function sameArticle(a, b) {
  try {
    const x = new URL(a), y = new URL(b);
    const host = u => u.hostname.toLowerCase().replace(/^www\./, '');
    return host(x) === host(y) && x.pathname.replace(/\/+$/, '') === y.pathname.replace(/\/+$/, '');
  } catch { return false; }
}

const httpish = u => { try { return ['http:', 'https:'].includes(new URL(u).protocol); } catch { return false; } };

/** Electron·앱 표시를 뺀 UA(일부 로그인 페이지가 낯선 브라우저를 막는다). 안드로이드 modernUserAgent와 같은 뜻. */
const modernUserAgent = ua => ua.replace(/\s(Electron|Gloss|gloss-desktop-ui)\/\S+/g, '');

function createArticleBrowser({request, mainWindow, publish, dist, onOpened}) {
  let s = null; // 지금 세션(창 하나)
  let script = null;
  const barURL = pathToFileURL(path.join(dist, 'browser.html')).href;
  const prepared = new Set();

  function prepareSession(sourceId) {
    const ses = session.fromPartition(`persist:source-${sourceId}`);
    if (prepared.has(sourceId)) return ses;
    prepared.add(sourceId);
    ses.setUserAgent(modernUserAgent(ses.getUserAgent()));
    ses.setPermissionRequestHandler((_, __, cb) => cb(false));
    ses.setPermissionCheckHandler(() => false);
    ses.on('will-download', e => { e.preventDefault(); if (s) toast('이 화면에서는 파일을 받을 수 없어요'); });
    return ses;
  }

  // ── 상태 ──
  function snapshot() {
    if (!s) return {phase: 'idle'};
    const url = s.site?.webContents.getURL() || s.r.open;
    let host = ''; try { host = new URL(url).hostname.replace(/^www\./, ''); } catch {}
    return {
      phase: s.phase, reason: s.reason, message: s.message, sourceName: s.r.sourceName, host, paid: s.r.paid,
      note: s.r.note, canLogin: !!loginFor(), canGoBack: !!s.site?.webContents.navigationHistory.canGoBack(),
      loading: s.loading, extracting: s.extracting, manual: !s.target,
    };
  }
  function emit() {
    const st = snapshot();
    publish('browser', st);
    if (s?.bar && !s.bar.webContents.isDestroyed()) s.bar.webContents.send('browser-state', st);
  }
  function toast(message) { if (!s) return; s.message = message; emit(); const cur = s; setTimeout(() => { if (s === cur && s.message === message) { s.message = null; emit(); } }, 3500); }
  function loginFor() {
    if (!s) return null;
    const here = s.site?.webContents.getURL();
    if (s.r.loginUrl && (!here || !s.target || sameArticle(here, s.target) || s.r.paid)) return s.r.loginUrl;
    return null;
  }

  // ── 창 ──
  function layout() {
    if (!s) return;
    const {width, height} = s.win.getContentBounds();
    s.bar.setBounds({x: 0, y: 0, width, height: BAR_HEIGHT});
    s.site.setBounds({x: 0, y: BAR_HEIGHT, width, height: Math.max(0, height - BAR_HEIGHT)});
  }

  function makeWindow(r) {
    const parent = mainWindow();
    const win = new BaseWindow({width: 1120, height: 860, minWidth: 640, minHeight: 480, show: false, title: r.sourceName || '기사',
      backgroundColor: '#ffffff', ...(process.platform === 'win32' ? {icon: path.join(dist, 'gloss.ico')} : {})});
    const bar = new WebContentsView({webPreferences: {preload: path.join(__dirname, 'browser-preload.cjs'), contextIsolation: true, sandbox: true, nodeIntegration: false, spellcheck: false}});
    const ses = prepareSession(r.sourceId);
    const site = new WebContentsView({webPreferences: {session: ses, contextIsolation: true, sandbox: true, nodeIntegration: false, webSecurity: true, backgroundThrottling: false, spellcheck: false, safeDialogs: true}});
    win.contentView.addChildView(site);
    win.contentView.addChildView(bar);
    bar.webContents.setWindowOpenHandler(() => ({action: 'deny'}));
    bar.webContents.on('will-navigate', e => e.preventDefault());
    bar.webContents.loadURL(barURL);
    win.on('resize', layout);
    win.on('closed', () => { if (s && s.win === win) end(null); });
    parent?.once('closed', () => { if (!win.isDestroyed()) win.destroy(); });
    return {win, bar, site};
  }

  function wireSite(cur) {
    const wc = cur.site.webContents;
    // 로그인(Google 등 SSO)은 팝업 창을 열고 끝나면 스스로 닫는다 → 같은 세션의 작은 창으로 허용(http/https만).
    wc.setWindowOpenHandler(({url}) => httpish(url)
      ? {action: 'allow', overrideBrowserWindowOptions: {width: 520, height: 720, autoHideMenuBar: true, webPreferences: {contextIsolation: true, sandbox: true, nodeIntegration: false}}}
      : {action: 'deny'});
    wc.on('did-create-window', child => { child.setMenu?.(null); child.webContents.on('will-download', e => e.preventDefault()); });
    wc.on('will-navigate', (e, url) => { if (!httpish(url) && !/^(about|blob|data):/.test(url)) e.preventDefault(); });
    wc.on('did-start-loading', () => { if (s !== cur) return; cur.loading = true; emit(); });
    wc.on('did-stop-loading', () => { if (s !== cur) return; cur.loading = false; emit(); });
    wc.on('did-start-navigation', ({url, isMainFrame, isSameDocument}) => {
      if (s !== cur || !isMainFrame || isSameDocument) return;
      // 다른 페이지로 옮기면 "본문 못 찾음" 안내는 낡은 말이 된다 → 기본 안내로.
      const prev = wc.getURL();
      if (cur.phase === 'browse' && ['NOT_ARTICLE', 'SLOW'].includes(cur.reason) && prev && !sameArticle(prev, url)) { cur.reason = 'MANUAL'; emit(); }
    });
    wc.on('did-navigate', () => emit());
    wc.on('did-navigate-in-page', () => emit());
    // 광고 때문에 다 불러오기가 한참 늦는 사이트: 화면이 그려지면 미리 한 번 시도.
    wc.on('dom-ready', () => { if (s === cur && cur.phase === 'fetching' && !cur.autoTimer) scheduleAuto(cur, 2500); });
    wc.on('did-finish-load', () => {
      if (s !== cur) return;
      if (cur.phase === 'fetching') scheduleAuto(cur, 700);
      // 로그인 페이지에서 기사로 돌아왔다 → 잠깐 기다렸다가 본문을 다시 뽑는다.
      if (cur.loginPending && cur.target && sameArticle(cur.target, wc.getURL())) {
        cur.loginPending = false;
        setTimeout(() => { if (s === cur) void attempt(cur, false); }, 1500);
      }
    });
    wc.on('did-fail-load', (_, code, desc, url, isMainFrame) => {
      if (s !== cur || !isMainFrame || code === -3) return; // -3: 사용자가 옮겨서 취소됨
      if (cur.phase === 'fetching') fail(cur, '인터넷 연결을 확인하고 다시 시도해 주세요.');
    });
    wc.on('render-process-gone', () => { if (s === cur) fail(cur, '브라우저가 멈췄어요. 다시 열어 주세요.'); });
  }

  function scheduleAuto(cur, ms) {
    if (cur.phase !== 'fetching') return;
    clearTimeout(cur.autoTimer);
    cur.autoTimer = setTimeout(() => { cur.autoTimer = null; void attempt(cur, true); }, ms);
  }

  function fail(cur, message) {
    clearTimeout(cur.autoTimer); clearTimeout(cur.timeout);
    cur.phase = 'failed'; cur.message = message;
    emit();
  }

  function showWindow(cur) {
    if (cur.win.isDestroyed()) return;
    layout();
    cur.win.show(); cur.win.focus();
  }

  async function extractScript() {
    if (!script) script = (await request('articles.script')).script;
    return script;
  }

  /** 지금 페이지에서 본문을 뽑아 백엔드에 넘긴다(정리·판정·저장은 백엔드가 안드로이드와 같은 코드로). */
  async function attempt(cur, auto, last = false) {
    if (s !== cur || cur.extracting || cur.finished) return;
    cur.extracting = true; emit();
    const wc = cur.site.webContents;
    let result = null;
    try {
      const code = await extractScript();
      result = await Promise.race([wc.executeJavaScript(code, true), new Promise(r => setTimeout(() => r(null), 10000))]);
    } catch { result = null; }
    let r = null;
    try {
      r = await request('articles.extracted', {json: result ? JSON.stringify(result) : '', here: wc.isDestroyed() ? '' : wc.getURL(), target: cur.target || '', auto: cur.phase === 'fetching'});
    } catch (e) { r = {verdict: 'ERROR', error: e.message}; }
    cur.extracting = false;
    if (s !== cur || cur.finished) return;
    if (r.verdict === 'OK' && r.id) { finish(cur, r.id); return; }
    if (auto) {
      if (cur.phase !== 'fetching') { emit(); return; }
      cur.autoAttempts++;
      if (!last && cur.autoAttempts < 3 && cur.loading) { scheduleAuto(cur, 2000); return; }
      if (!last && cur.autoAttempts < 2) { scheduleAuto(cur, 1500); return; }
      clearTimeout(cur.timeout);
      cur.phase = 'browse';
      cur.reason = r.verdict === 'PAYWALL' ? 'PAYWALL' : (cur.loading && (r.paragraphs || 0) < 2 ? 'SLOW' : 'NOT_ARTICLE');
      emit();
      showWindow(cur);
    } else {
      if (r.verdict === 'ERROR') toast(r.error || '저장하지 못했어요. 다시 눌러 주세요');
      else toast(r.verdict === 'PAYWALL' ? '아직 전체 기사가 보이지 않아요. 로그인했는지 확인해 주세요' : '이 페이지에서 기사 본문을 찾지 못했어요');
      if (r.verdict === 'PAYWALL' && cur.phase === 'browse' && cur.reason !== 'PAYWALL' && cur.target) { cur.reason = 'PAYWALL'; emit(); }
    }
  }

  function finish(cur, id) {
    cur.finished = true;
    clearTimeout(cur.autoTimer); clearTimeout(cur.timeout);
    end({articleId: id});
  }

  /** 세션을 끝내고 기다리던 렌더러 요청을 푼다(창도 닫는다). */
  function end(value) {
    const cur = s; if (!cur) return;
    s = null;
    clearTimeout(cur.autoTimer); clearTimeout(cur.timeout);
    if (!cur.win.isDestroyed()) {
      cur.site.webContents.close?.();
      cur.win.destroy();
    }
    const main = mainWindow();
    if (value && main && !main.isDestroyed()) { main.show(); main.focus(); }
    publish('browser', {phase: 'idle'});
    cur.resolve(value);
  }

  /** 기사 주소(붙여 넣은 글) 또는 매체 홈을 연다. 끝나면 {articleId} 또는 null(닫음·취소). */
  async function open(params) {
    const r = await request('articles.resolve', params);
    if (r.existingId != null) return {articleId: r.existingId};
    if (!SOURCE_ID.test(r.sourceId) || !httpish(r.open)) throw Error('기사 주소를 확인해 주세요');
    if (s) end(null);
    return new Promise(resolve => {
      const {win, bar, site} = makeWindow(r);
      const cur = {r, win, bar, site, resolve, target: r.manual ? null : r.clean, phase: r.manual ? 'browse' : 'fetching', reason: r.manual ? 'MANUAL' : null,
        message: null, loading: false, extracting: false, finished: false, autoAttempts: 0, autoTimer: null, timeout: null, loginPending: false};
      s = cur;
      wireSite(cur);
      layout();
      emit();
      site.webContents.loadURL(r.open).catch(() => {});
      if (cur.phase === 'browse') showWindow(cur);
      else cur.timeout = setTimeout(() => { if (s === cur && cur.phase === 'fetching') void attempt(cur, true, true); }, 20000);
      onOpened?.(cur);
    });
  }

  /** 도구 막대·앱 화면에서 온 동작. */
  function act(name) {
    const cur = s; if (!cur) return;
    const wc = cur.site.webContents;
    switch (name) {
      case 'extract': void attempt(cur, false); break;
      case 'login': { const url = loginFor(); if (url) { cur.loginPending = true; cur.phase = 'browse'; cur.reason = 'PAYWALL'; emit(); wc.loadURL(url).catch(() => {}); } break; }
      case 'back': if (wc.navigationHistory.canGoBack()) wc.navigationHistory.goBack(); break;
      case 'reload': wc.reload(); break;
      case 'retry': if (cur.target) { cur.phase = 'fetching'; cur.message = null; cur.autoAttempts = 0; emit(); wc.loadURL(cur.target).catch(() => {}); clearTimeout(cur.timeout); cur.timeout = setTimeout(() => { if (s === cur && cur.phase === 'fetching') void attempt(cur, true, true); }, 20000); } break;
      case 'show': clearTimeout(cur.autoTimer); clearTimeout(cur.timeout); cur.phase = 'browse'; cur.reason = cur.reason || 'NOT_ARTICLE'; cur.message = null; emit(); showWindow(cur); break;
      case 'external': { const u = wc.getURL(); if (/^https:\/\//.test(u)) void shell.openExternal(u); break; }
      case 'close': end(null); break;
    }
  }

  ipcMain.handle('browser-act', (event, name) => {
    if (!s || event.sender !== s.bar.webContents || typeof name !== 'string') throw Error('Denied');
    act(name);
  });
  ipcMain.handle('browser-get', event => {
    if (!s || event.sender !== s.bar.webContents) throw Error('Denied');
    return snapshot();
  });

  return {
    /** 렌더러 control 중 이 모듈이 맡는 것. */
    handles: action => ['openArticle', 'openSource', 'browser'].includes(action),
    control(action, value) {
      if (action === 'openArticle') return open({url: value});
      if (action === 'openSource') return open({sourceId: value});
      if (action === 'browser') { act(value); return snapshot(); }
      throw Error('Denied');
    },
    /** 점검용(smoke): 지금 창. */
    current: () => s,
    snapshot,
  };
}

module.exports = {createArticleBrowser, sameArticle, modernUserAgent};
