// Gloss PC 앱으로 보낼 gloss:// 링크 만들기(순수 함수, link.test.mjs).
//
// Windows의 Chrome·Edge·Whale은 바깥 앱 링크가 2,048자를 넘으면 열지 않는다. 그래서 링크 전체를 [MAX_LINK]자 안에 맞춘다.
// 공백은 '+'(앱은 URLSearchParams로 읽어 공백으로 되돌린다)로 써서 영어 글을 더 많이 담고, 넘치면 문장 끝에서 자르고 cut=1을 붙인다.
// 앱은 단어·짧은 구(4단어까지)면 뜻 창을 바로 띄우고(단어장에는 사용자가 눌러야 넣는다), 그 밖은 받은 글을 먼저 보여 주고 사용자가 눌러야 연다.

export const MAX_LINK = 2000;
const TEXT_PREFIX = 'gloss://text?t=';

/** 제어문자(줄바꿈·탭 제외)를 빼고, 줄바꿈을 맞추고, 빈 줄은 하나로. */
export function cleanText(raw) {
  return String(raw ?? '')
    .replace(/\r\n?/g, '\n')
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F\uFEFF]/g, '')
    .replace(/[ \t\u00A0]+\n/g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

const encode = text => encodeURIComponent(text).replace(/%20/g, '+');

/** 고른 글 → gloss://text 링크. 글자가 없으면 null. 길면 앞부분만(문장 끝에서) 보내고 cut=1. */
export function textLink(raw) {
  const text = cleanText(raw);
  if (!/\p{L}/u.test(text)) return null;
  const full = TEXT_PREFIX + encode(text);
  if (full.length <= MAX_LINK) return full;
  const budget = MAX_LINK - '&cut=1'.length;
  // 들어가는 만큼 찾는다(인코딩 길이가 글자마다 달라 이분 탐색).
  let lo = 0, hi = text.length;
  while (lo < hi) {
    const mid = Math.ceil((lo + hi) / 2);
    if ((TEXT_PREFIX + encode(safeSlice(text, mid))).length <= budget) lo = mid; else hi = mid - 1;
  }
  let part = safeSlice(text, lo);
  // 문장 끝(. ! ? 또는 줄바꿈)에서 자른다. 너무 앞이면(절반 안쪽) 단어 끝에서.
  const sentence = Math.max(part.lastIndexOf('. '), part.lastIndexOf('! '), part.lastIndexOf('? '), part.lastIndexOf('\n'));
  if (sentence > part.length / 2) part = part.slice(0, sentence + 1);
  else if (part.lastIndexOf(' ') > part.length / 2) part = part.slice(0, part.lastIndexOf(' '));
  part = part.trim();
  return /\p{L}/u.test(part) ? TEXT_PREFIX + encode(part) + '&cut=1' : null;
}

/** 이 페이지 → gloss://open 링크(http/https, 계정 정보 없는 주소만). 앱이 앱 안 브라우저로 본문을 가져온다. */
export function openLink(pageUrl) {
  let url;
  try { url = new URL(pageUrl); } catch { return null; }
  if ((url.protocol !== 'https:' && url.protocol !== 'http:') || url.username || url.password) return null;
  const link = 'gloss://open?url=' + encodeURIComponent(url.href);
  return link.length <= MAX_LINK ? link : null;
}

/** 글자 단위로 자르되 서로게이트 쌍(이모지 등) 가운데서 자르지 않는다. */
function safeSlice(text, n) {
  const s = text.slice(0, n);
  return /[\uD800-\uDBFF]$/.test(s) ? s.slice(0, -1) : s;
}
