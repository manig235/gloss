// Gloss PC 셸: 창 하나 + JVM 백엔드(stdio JSON). 창을 닫으면 앱도 꺼진다(알림·트레이 없음).
const {app, BrowserWindow, ipcMain, shell, dialog, session} = require('electron');
const fs = require('node:fs');
const path = require('node:path');
const {pathToFileURL} = require('node:url');
const {StringDecoder} = require('node:string_decoder');
const {validCall, validArticleControl, isAuthLink, isExternalLink, parseGlossLink} = require('./validation.cjs');
const {appHome, dataHome, startBackend} = require('./backend.cjs');
const {createUpdater} = require('./updates.cjs');
const {createArticleBrowser} = require('./browser.cjs');

app.setName('Gloss');
const home = appHome(app);
const data = dataHome(app);
fs.mkdirSync(path.join(data, 'shell'), {recursive: true});
app.setPath('userData', path.join(data, 'shell'));

const entry = path.resolve(__dirname, '../dist/index.html');
const allowedURL = pathToFileURL(entry).href;
let main = null, backend = null, quitting = false, shellError = null, nextId = 1;
const pending = new Map();
/** 다른 곳(gloss:// 링크)에서 받아 사용자 확인을 기다리는 글·기사 주소. 바로 분석하지 않는다. */
let inbound = null;
/**
 * 뜻 창(다른 곳에서 보낸 단어·짧은 구): 백엔드 "quick.state" 알림의 마지막 값(QuickMeaningUi.toJson, 닫히면 null).
 * 셸 상태로 넘겨서 링크로 앱이 켜질 때처럼 화면이 늦게 떠도 보이게 한다.
 */
let quick = null;
/** 백엔드를 띄운 뒤에 풀린다(받은 링크는 그때부터 처리). */
let backendLaunched;
const launched = new Promise(resolve => { backendLaunched = resolve; });
/** 받은 gloss:// 링크를 온 순서대로 하나씩(짧은 글인지 백엔드에 물어봐야 해서 비동기). */
let links = Promise.resolve();

const updater = createUpdater({
  file: path.join(data, 'updates.json'), current: app.getVersion(), arch: app.runningUnderARM64Translation ? 'arm64' : process.arch,
  fetcher: (...args) => session.fromPartition('gloss-public-updates').fetch(...args),
  onChange: () => publishShell(),
});

function shellState() { return {error: shellError, version: app.getVersion(), update: updater.snapshot(), inbound, quick}; }
function publishShell() { if (main && !main.isDestroyed()) main.webContents.send('shell', shellState()); }
function publishEvent(name, value) { if (main && !main.isDestroyed()) main.webContents.send('event', {name, data: value}); }
const trusted = event => event.sender === main?.webContents && event.senderFrame === event.sender.mainFrame && event.senderFrame.url.split('?')[0] === allowedURL;

/** 백엔드에 요청 하나. 응답(reply)이 오면 풀린다. */
function request(action, params = {}, timeoutMs = 180000) {
  return new Promise((resolve, reject) => {
    if (!backend?.stdin.writable) { reject(Error(shellError || '백엔드가 준비되지 않았어요.')); return; }
    const id = nextId++;
    const timer = setTimeout(() => { pending.delete(id); reject(Error('응답이 늦어요. 다시 시도해 주세요.')); }, timeoutMs);
    pending.set(id, {resolve, reject, timer});
    backend.stdin.write(JSON.stringify({...params, id, action}) + '\n');
  });
}

function launchBackend() {
  try { backend = startBackend({app, home, data}); } catch (e) { shellError = e.message; publishShell(); return; }
  backend.stderr.resume(); // 표준 오류는 저장하지 않는다(토큰·기사 내용이 섞일 수 있다).
  let buffer = '';
  const decoder = new StringDecoder('utf8');
  backend.stdout.on('data', bytes => {
    buffer += decoder.write(bytes);
    if (buffer.length > 64 * 1024 * 1024) { backend.kill(); return; }
    let end;
    while ((end = buffer.indexOf('\n')) >= 0) {
      const line = buffer.slice(0, end); buffer = buffer.slice(end + 1);
      let m; try { m = JSON.parse(line); } catch { continue; }
      if (m.type === 'reply') {
        const p = pending.get(m.id); if (!p) continue;
        pending.delete(m.id); clearTimeout(p.timer);
        m.ok ? p.resolve(m.result) : p.reject(Error(m.error || '요청을 처리하지 못했어요.'));
      } else if (m.type === 'event') {
        if (m.name === 'quick.state') { quick = m.data?.ui ?? null; publishShell(); }
        else publishEvent(m.name, m.data);
      }
      else if (m.type === 'ready') { shellError = null; publishEvent('state', m.state); publishShell(); }
      else if (m.type === 'openUrl' && isAuthLink(m.url)) void shell.openExternal(m.url);
      else if (m.type === 'fatal') { shellError = m.message; publishShell(); }
    }
  });
  backend.on('error', () => { shellError = 'Java를 실행하지 못했어요. 앱을 다시 받아 주세요.'; publishShell(); });
  backend.on('exit', () => {
    for (const p of pending.values()) { clearTimeout(p.timer); p.reject(Error('백엔드가 종료됐어요.')); }
    pending.clear();
    quick = null;
    if (!quitting) { shellError = shellError || '백엔드가 종료됐어요. 앱을 다시 실행해 주세요.'; publishShell(); }
  });
}

function createWindow() {
  main = new BrowserWindow({
    width: 1280, height: 860, minWidth: 760, minHeight: 540, title: 'Gloss', backgroundColor: '#ffffff', show: false,
    icon: path.join(__dirname, '../dist', process.platform === 'win32' ? 'gloss.ico' : 'gloss.png'),
    webPreferences: {preload: path.join(__dirname, 'preload.cjs'), contextIsolation: true, sandbox: true, nodeIntegration: false, webSecurity: true, devTools: !app.isPackaged, spellcheck: false},
  });
  main.setMenu(null);
  main.webContents.setWindowOpenHandler(() => ({action: 'deny'}));
  main.webContents.on('will-navigate', e => e.preventDefault());
  main.webContents.on('will-attach-webview', e => e.preventDefault());
  main.once('ready-to-show', () => { if (!process.env.GLOSS_HIDDEN) main.show(); });
  main.loadFile(entry);
}

/** 실행 인자·두 번째 실행·Mac open-url로 온 gloss:// 링크. 뜻 창이나 확인 창을 띄우고(셸 상태) 창을 앞으로. */
function receiveLinks(args) {
  for (const arg of args) {
    const link = parseGlossLink(arg);
    if (!link) continue;
    links = links.then(() => handleLink(link)).catch(() => {});
    if (main && !main.isDestroyed()) { if (main.isMinimized()) main.restore(); main.show(); main.focus(); }
    return;
  }
}

/**
 * 받은 링크 하나. 보낸 글이 짧은 글(단어·4단어까지의 구 — 판정은 백엔드 reader/QuickText)이면 확인 창 없이 뜻 창을 연다:
 * 뜻만 보여 주고 단어장에는 사용자가 눌러야 넣는다(글 문서도 만들지 않는다). 그 밖(문장 이상·기사 주소)은 지금처럼 확인 창.
 */
async function handleLink(link) {
  await launched;
  if (link.kind === 'text') {
    const r = await request('quick.open', {text: link.text}).catch(() => null);
    if (r?.opened) { if (inbound) { inbound = null; publishShell(); } return; }
  }
  inbound = link;
  publishShell();
  // 확인 창과 뜻 창이 겹치지 않게 열려 있던 뜻 창은 닫는다.
  await request('quick.close').catch(() => {});
}

async function saveText(defaultPath, text, filters) {
  const result = await dialog.showSaveDialog(main, {defaultPath, filters});
  if (result.canceled || !result.filePath) return null;
  fs.writeFileSync(result.filePath, text, 'utf8');
  return path.basename(result.filePath);
}

ipcMain.handle('get-shell', event => { if (!trusted(event)) throw Error('Denied'); return shellState(); });
ipcMain.handle('call', (event, action, params) => {
  if (!trusted(event) || !validCall(action, params)) throw Error('Denied');
  return request(action, params);
});
// 앱 안 브라우저(기사 로그인·본문 가져오기, browser.cjs).
const articleBrowser = createArticleBrowser({request, mainWindow: () => main, publish: publishEvent, dist: path.dirname(entry)});

ipcMain.handle('control', async (event, action, value) => {
  if (!trusted(event)) throw Error('Denied');
  if (articleBrowser.handles(action)) { if (!validArticleControl(action, value)) throw Error('Denied'); return articleBrowser.control(action, value); }
  switch (action) {
    case 'exportCsv': { const r = await request('vocab.csv'); return saveText(r.name, r.text, [{name: 'CSV', extensions: ['csv']}]); }
    case 'exportVocab': { const r = await request('vocab.export'); return saveText(r.name, r.text, [{name: 'Gloss 단어장', extensions: ['json']}]); }
    case 'importVocab': {
      const r = await dialog.showOpenDialog(main, {properties: ['openFile'], filters: [{name: 'Gloss 단어장', extensions: ['json']}]});
      if (r.canceled || !r.filePaths[0]) return null;
      if (fs.statSync(r.filePaths[0]).size > 50 * 1024 * 1024) throw Error('파일이 너무 커요.');
      return request('vocab.import', {text: fs.readFileSync(r.filePaths[0], 'utf8')});
    }
    case 'openExternal': if (isExternalLink(value)) return shell.openExternal(value); throw Error('Denied');
    // 보낸 글·기사 링크 확인 창: accept면 글은 글 문서로 저장해 id를, 기사는 주소를 돌려준다(화면이 앱 안 브라우저로 연다).
    case 'inbound': {
      const link = inbound;
      inbound = null;
      publishShell();
      if (value !== 'accept' || !link) return null;
      if (link.kind === 'text') return request('articles.text', {text: link.text});
      return {url: link.url};
    }
    case 'checkUpdate': { const s = await updater.check(true); return {text: s.error || s.available?.text || '새 버전이 없어요.'}; }
    case 'downloadUpdate': { const u = updater.snapshot().available; if (u) return shell.openExternal(u.url); return null; }
    default: throw Error('Denied');
  }
});

// gloss:// 링크(브라우저 확장 "Gloss로 분석"). Windows는 배포본이 처음 켜질 때 사용자 레지스트리에(설치 프로그램도 등록),
// Mac은 Info.plist(package_mac.py)로 등록된다. Mac은 링크가 open-url로 온다(앱이 꺼져 있었어도) — ready 전에 붙인다.
if (app.isPackaged && process.platform === 'win32') app.setAsDefaultProtocolClient('gloss');
app.on('open-url', (event, url) => { event.preventDefault(); receiveLinks([url]); });

if (!app.requestSingleInstanceLock()) app.quit();
else {
  // Windows: 앱이 켜져 있으면 새 실행의 인자로 링크가 온다.
  app.on('second-instance', (_, argv) => { if (main) { if (main.isMinimized()) main.restore(); main.show(); main.focus(); } receiveLinks(argv); });
  receiveLinks(process.argv.slice(1));
  app.whenReady().then(() => {
    // 앱 화면은 동봉한 파일만 읽는다(네트워크 차단). 로그인은 기본 브라우저, 업데이트 확인은 별도 세션.
    const s = session.defaultSession;
    s.webRequest.onBeforeRequest({urls: ['http://*/*', 'https://*/*', 'ws://*/*', 'wss://*/*']}, (_, cb) => cb({cancel: true}));
    s.setPermissionRequestHandler((_, __, cb) => cb(false));
    s.setPermissionCheckHandler(() => false);
    launchBackend();
    backendLaunched();
    createWindow();
    // 개발용 자동 점검(tests/smoke.cjs): 배포본에서는 쓰지 않는다.
    if (!app.isPackaged && process.env.GLOSS_SMOKE_SCRIPT) require(path.resolve(process.env.GLOSS_SMOKE_SCRIPT))({app, window: () => main, request, browser: articleBrowser, receiveLinks});
    if (!process.env.GLOSS_NO_UPDATE_CHECK) { void updater.check(); setInterval(() => void updater.check(), 60 * 60 * 1000).unref(); }
  }).catch(() => { dialog.showErrorBox('Gloss', '앱을 실행하지 못했어요. 압축을 모두 푼 뒤 다시 실행해 주세요.'); app.quit(); });
}

// 창을 닫으면 앱도 끈다(모든 OS). 백엔드는 표준 입력이 닫히면 저장·Codex 종료 후 스스로 끝난다.
app.on('window-all-closed', () => app.quit());
app.on('before-quit', () => {
  quitting = true;
  try { backend?.stdin.end(); } catch {}
  const b = backend;
  if (b) setTimeout(() => { try { b.kill(); } catch {} }, 4000).unref();
});
