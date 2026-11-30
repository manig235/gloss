/*
 * Gloss 본문 추출(Readability.js 뒤에 붙여 실행한다).
 * __glossExtract(phrases) → { title, byline, published, siteName, lang, url, canonical, blocks:[{k,x}],
 *                             hints:[...], notFree, wall, length }
 * k: "p"(문단) | "h"(소제목) | "li"(목록) | "q"(인용). 평문만 돌려주고 판단(유료 벽, 정리)은 앱(Kotlin)이 한다.
 */
function __glossExtract(phrases) {
  var out = { blocks: [], hints: [], notFree: false, wall: false };
  try {
    out.url = location.href;
    var canon = document.querySelector('link[rel="canonical"]');
    out.canonical = canon ? canon.href : null;
    var meta = function (sel) {
      var e = document.querySelector(sel);
      return e ? (e.getAttribute('content') || '').trim() : '';
    };

    // JSON-LD: 유료 기사 표시(isAccessibleForFree=false), 발행 시각.
    var ldPublished = '';
    document.querySelectorAll('script[type="application/ld+json"]').forEach(function (s) {
      var t = s.textContent || '';
      if (/"isAccessibleForFree"\s*:\s*"?(false|False)"?/.test(t)) out.notFree = true;
      if (!ldPublished) {
        var m = t.match(/"datePublished"\s*:\s*"([^"]+)"/);
        if (m) ldPublished = m[1];
      }
    });

    // 화면에 보이는 유료 벽·로그인 벽 요소.
    var wallSel = '[id*="paywall" i],[class*="paywall" i],[data-testid*="paywall" i],#gateway-content,' +
      '[class*="regwall" i],[id*="regwall" i],.tp-modal,.tp-backdrop,[class*="piano" i][class*="modal" i],' +
      '[data-qa*="paywall" i],[class*="subscriber-only" i],[class*="meteredContent" i]';
    try {
      document.querySelectorAll(wallSel).forEach(function (e) {
        if (out.wall) return;
        var r = e.getBoundingClientRect();
        if (r.width > 40 && r.height > 40 && getComputedStyle(e).visibility !== 'hidden') out.wall = true;
      });
    } catch (e) {}

    // 보이는 글자에서 유료 벽 문구 찾기(문구 목록은 앱이 넘긴다).
    var bodyText = ((document.body && document.body.innerText) || '').toLowerCase();
    (phrases || []).forEach(function (p) { if (bodyText.indexOf(p) >= 0) out.hints.push(p); });

    var art = null;
    try {
      var clone = document.cloneNode(true);
      // Readability 전에 사진 설명·뉴스레터·관련 기사 상자를 뺀다(본문을 통째로 지우지 않게 짧은 것만).
      var junkSel = 'figcaption,aside,[aria-hidden="true"],[class*="caption" i],[class*="credit" i],' +
        '[class*="newsletter" i],[class*="promo" i],[class*="related" i],[class*="advert" i],[class*="ad-slot" i],' +
        '[class*="share" i],[class*="social" i],[data-testid*="newsletter" i],[data-component*="newsletter" i],' +
        '[data-component*="ad-slot" i],[data-component*="advertisement" i]';
      out.removed = 0;
      var dropJunk = function (root) {
        root.querySelectorAll(junkSel).forEach(function (e) {
          if ((e.textContent || '').replace(/\s+/g, ' ').length < 600 && e.tagName !== 'BODY' && e.tagName !== 'ARTICLE' && e.tagName !== 'MAIN') {
            e.remove(); out.removed++;
          }
        });
      };
      dropJunk(clone);
      // Readability가 고치기 전의 <article>(페이지에 하나일 때만) — 아래 대체 판단에 쓴다.
      var articles = document.querySelectorAll('article');
      var whole = articles.length === 1 ? articles[0].cloneNode(true) : null;
      art = new Readability(clone, { charThreshold: 250, keepClasses: false }).parse();
      // 광고 칸 때문에 본문이 여러 상자로 나뉜 페이지(창을 보여 줄 때의 BBC 등)에서는 Readability가 한 상자만 고른다.
      // <article> 안 문단 글자가 고른 본문보다 훨씬 많으면 <article> 전체를 본문으로 쓴다.
      if (whole) {
        dropJunk(whole);
        var pText = 0;
        whole.querySelectorAll('p').forEach(function (p) { pText += (p.textContent || '').trim().length; });
        var got = art ? (art.textContent || '').length : 0;
        if (pText >= 1500 && got < pText * 0.6) {
          art = art || {};
          art.content = whole.innerHTML;
          out.wholeArticle = true;
        }
      }
    } catch (e) { out.error = String(e); }

    out.title = (art && art.title) || meta('meta[property="og:title"]') || document.title || '';
    out.byline = (art && art.byline) || meta('meta[name="author"]') || meta('meta[property="article:author"]') || '';
    out.published = meta('meta[property="article:published_time"]') || (art && art.publishedTime) ||
      ldPublished || meta('meta[name="date"]') || meta('meta[itemprop="datePublished"]') ||
      ((document.querySelector('time[datetime]') || {}).getAttribute ? document.querySelector('time[datetime]').getAttribute('datetime') : '') || '';
    out.siteName = (art && art.siteName) || meta('meta[property="og:site_name"]') || '';
    out.lang = (art && art.lang) || document.documentElement.lang || '';
    out.ogType = meta('meta[property="og:type"]').toLowerCase();
    out.length = (art && art.length) || 0;

    if (art && art.content) {
      var div = document.createElement('div');
      div.innerHTML = art.content;
      div.querySelectorAll('figure,figcaption,picture,video,audio,iframe,button,form,nav,footer,aside,noscript,' +
        'style,script,svg,table,[aria-hidden="true"],[hidden]').forEach(function (e) { e.remove(); });
      div.querySelectorAll('br').forEach(function (b) { b.replaceWith('\n'); });
      var sel = 'p,h1,h2,h3,h4,h5,h6,li,blockquote,pre';
      div.querySelectorAll(sel).forEach(function (e) {
        // 가장 안쪽 블록만(blockquote>p, li>p 중복 방지).
        if (e.querySelector(sel)) return;
        var tag = e.tagName.toLowerCase();
        var k = tag.charAt(0) === 'h' ? 'h' : tag === 'li' ? 'li' : (e.closest('blockquote') ? 'q' : 'p');
        var x = (e.textContent || '').trim();
        if (x) out.blocks.push({ k: k, x: x });
      });
      // 블록 태그 없이 글자만 있는 본문(드묾): 줄 단위로.
      if (!out.blocks.length) {
        (div.textContent || '').split(/\n\s*\n/).forEach(function (x) {
          x = x.trim();
          if (x) out.blocks.push({ k: 'p', x: x });
        });
      }
    }
  } catch (e) {
    out.error = String(e);
  }
  return out;
}
