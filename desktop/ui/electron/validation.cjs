// 렌더러가 보낼 수 있는 백엔드 요청(허용 목록)과 값 모양 검사. 렌더러는 파일 경로·임의 URL을 넘기지 못한다.
const ACTIONS = new Set([
  'app.state', 'auth.login', 'auth.cancel', 'auth.logout', 'auth.reopen', 'models.list', 'settings.set', 'home',
  'articles.list', 'articles.sample', 'reader.open', 'reader.close', 'reader.word', 'reader.sentence', 'reader.marker',
  'reader.closePopup', 'reader.add', 'reader.remove', 'reader.retryPopup', 'reader.retryExplain', 'reader.retryParagraph',
  'reader.visible', 'reader.settled', 'vocab.list', 'vocab.delete', 'review.start', 'review.state', 'review.hint',
  'review.submit', 'review.next', 'review.known', 'review.undoKnown',
  // 책(DesktopBooks.kt)
  'books.home', 'books.detail', 'books.download', 'books.delete', 'books.open', 'books.mode', 'books.chapter', 'books.source',
  'bible.home', 'bible.book', 'bible.notes', 'bible.locate',
  // 기사: 매체·주제 설정, 오늘의 기사(공식 RSS), 파비콘
  'sources.state', 'sources.set', 'sources.favicon', 'today',
  // 뜻 창(QuickHub.kt): 다른 곳에서 보낸 단어·짧은 구. 여는 것(quick.open)은 셸만, 화면은 지금 창의 key와 함께.
  'quick.askAi', 'quick.retry', 'quick.add', 'quick.remove', 'quick.close',
]);
// 셸(main)만 보내는 요청: 파일 내용이 오가거나 기사 담당의 브라우저 창이 쓰거나, 받은 gloss:// 링크를 연다.
const SHELL_ONLY = new Set(['vocab.csv', 'vocab.export', 'vocab.import', 'articles.add', 'articles.resolve', 'articles.script', 'articles.extracted', 'articles.text', 'quick.open']);

const int = v => Number.isSafeInteger(v) && v >= 0;
const READER_ID = /^[0-9a-f-]{36}$/;
// 책 slug: Standard Ebooks 경로("a-a-milne/winnie-the-pooh") 또는 성경 "bsb/GEN". 성경 권 코드: "GEN", "1CO".
const SLUG = /^[a-z0-9][a-z0-9-]*(\/[A-Za-z0-9][A-Za-z0-9-]*){1,3}$/;
const BIBLE_CODE = /^[1-3A-Z][A-Z0-9]{2}$/;

function validCall(action, params) {
  if (typeof action !== 'string' || !ACTIONS.has(action)) return false;
  if (!params || typeof params !== 'object' || Array.isArray(params)) return false;
  if (JSON.stringify(params).length > 100000) return false;
  if ('id' in params || 'action' in params) return false;
  if ('readerId' in params && (typeof params.readerId !== 'string' || !READER_ID.test(params.readerId))) return false;
  for (const key of ['paragraph', 'start', 'end', 'offset', 'first', 'last', 'articleId', 'cardId', 'chapter', 'index', 'verse']) if (key in params && !int(params[key])) return false;
  if ('slug' in params && (typeof params.slug !== 'string' || params.slug.length > 200 || !SLUG.test(params.slug))) return false;
  if ('code' in params && (typeof params.code !== 'string' || !BIBLE_CODE.test(params.code))) return false;
  if ('mode' in params && !['chapter', 'continuous'].includes(params.mode)) return false;
  if ('start' in params && 'end' in params && params.end <= params.start) return false;
  if ('typed' in params && (typeof params.typed !== 'string' || params.typed.length > 500)) return false;
  for (const key of ['device', 'phrase', 'giveUp']) if (key in params && typeof params[key] !== 'boolean') return false;
  // 뜻 창: 화면이 보고 있는 창(key, 1부터)에만. 그 사이 새 글이 와서 창이 바뀌었으면 백엔드가 무시한다.
  if (action.startsWith('quick.') && !(int(params.key) && params.key > 0 && Object.keys(params).length === 1)) return false;
  if (action === 'settings.set') {
    const s = params.settings;
    if (!s || typeof s !== 'object' || Array.isArray(s)) return false;
    if ('model' in s && s.model !== null && (typeof s.model !== 'string' || s.model.length > 200)) return false;
    if ('homeTab' in s && ![0, 1].includes(s.homeTab)) return false;
    if ('onboardingDone' in s && typeof s.onboardingDone !== 'boolean') return false;
    if ('showBibleNotes' in s && typeof s.showBibleNotes !== 'boolean') return false;
    if ('autoAdd' in s && typeof s.autoAdd !== 'boolean') return false;
    if ('newPerDay' in s && !(int(s.newPerDay) && s.newPerDay <= 500)) return false;
  }
  if (!validArticles(action, params)) return false;
  return true;
}

const ID = /^[a-z0-9-]{1,40}$/;
const idList = v => Array.isArray(v) && v.length <= 40 && v.every(x => typeof x === 'string' && ID.test(x));

/** 기사 요청의 값 모양. */
function validArticles(action, params) {
  if ('sourceId' in params && (typeof params.sourceId !== 'string' || !ID.test(params.sourceId))) return false;
  for (const key of ['refresh', 'cachedOnly']) if (key in params && typeof params[key] !== 'boolean') return false;
  if (action === 'sources.favicon' && !('sourceId' in params)) return false;
  if (action === 'sources.set') {
    if ('selected' in params && !idList(params.selected)) return false;
    if ('topics' in params && !idList(params.topics)) return false;
    if ('override' in params) {
      const o = params.override;
      if (!o || typeof o !== 'object' || Array.isArray(o) || typeof o.sourceId !== 'string' || !ID.test(o.sourceId)) return false;
      if (o.topics !== null && !idList(o.topics)) return false;
    }
  }
  return true;
}

/** 렌더러 → 셸 기사 동작(앱 안 브라우저): 붙여 넣은 글(주소 확인은 백엔드), 매체 홈, 브라우저 버튼. */
const BROWSER_ACTS = new Set(['extract', 'login', 'back', 'reload', 'retry', 'show', 'external', 'close']);
function validArticleControl(action, value) {
  if (action === 'openArticle') return typeof value === 'string' && value.trim().length > 0 && value.length <= 4000;
  if (action === 'openSource') return typeof value === 'string' && ID.test(value);
  if (action === 'browser') return BROWSER_ACTS.has(value);
  return false;
}

/** 로그인 주소는 OpenAI 인증 서버(https)만 연다. */
function isAuthLink(value) {
  if (typeof value !== 'string' || value.length > 16000) return false;
  try { const url = new URL(value); return url.protocol === 'https:' && !url.username && !url.password && url.hostname === 'auth.openai.com'; } catch { return false; }
}

/** 기사·프로젝트 페이지처럼 사용자가 눌러 여는 외부 링크(https만, 계정 정보 없는 주소). */
function isExternalLink(value) {
  if (typeof value !== 'string' || value.length > 4000) return false;
  try { const url = new URL(value); return url.protocol === 'https:' && !url.username && !url.password; } catch { return false; }
}

/**
 * gloss:// 링크(브라우저 확장·다른 앱에서 보냄). 아무 웹페이지나 열 수 있는 주소라 여기서는 모양만 보고,
 * 셸은 받은 내용을 화면에 보여 준 뒤 사용자가 눌러야 진행한다.
 * - gloss://text?t=<글>[&cut=1] → {kind: 'text', text, cut}: 줄바꿈·탭 말고 제어문자는 빼고 2만 자까지, 글자가 없으면 버린다.
 *   cut = 보낸 쪽(브라우저 확장)이 링크 길이 때문에 앞부분만 보냈다.
 * - gloss://open?url=<기사 주소> → {kind: 'open', url}: http/https만, 계정 정보 없는 주소.
 * 그 밖은 null.
 */
const MAX_LINK = 100000;
const MAX_TEXT = 20000;
function parseGlossLink(value) {
  if (typeof value !== 'string' || value.length > MAX_LINK || !/^gloss:/i.test(value)) return null;
  let link; try { link = new URL(value); } catch { return null; }
  if (link.protocol !== 'gloss:') return null;
  const kind = (link.hostname || link.pathname.replace(/^\/+/, '')).replace(/\/+$/, '').toLowerCase();
  if (kind === 'text') {
    const text = cleanSentText(link.searchParams.get('t') ?? link.searchParams.get('text') ?? '');
    return text ? {kind: 'text', text, cut: link.searchParams.get('cut') === '1'} : null;
  }
  if (kind === 'open') {
    const target = link.searchParams.get('url') ?? '';
    if (!target || target.length > 4000) return null;
    try {
      const url = new URL(target);
      if ((url.protocol === 'https:' || url.protocol === 'http:') && !url.username && !url.password) return {kind: 'open', url: url.href};
    } catch {}
  }
  return null;
}

function cleanSentText(raw) {
  const text = raw.replace(/\r\n?/g, '\n').replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F\uFEFF]/g, '').slice(0, MAX_TEXT).trim();
  return /\p{L}/u.test(text) ? text : '';
}

module.exports = {validCall, validArticleControl, isAuthLink, isExternalLink, parseGlossLink, ACTIONS, SHELL_ONLY};
