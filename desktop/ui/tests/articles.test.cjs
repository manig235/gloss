// 기사 기능의 셸 경계: 렌더러가 보낼 수 있는 기사 요청·브라우저 동작, 같은 기사 판별, UA 정리.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {validCall, validArticleControl} = require('../electron/validation.cjs');
const {sameArticle, modernUserAgent} = require('../electron/browser.cjs');

test('기사 요청: 값 모양, 저장·추출은 셸만', () => {
  assert.ok(validCall('sources.state', {}));
  assert.ok(validCall('sources.set', {selected: ['nyt', 'bbc'], topics: ['world']}));
  assert.ok(validCall('sources.set', {override: {sourceId: 'bbc', topics: null}}));
  assert.ok(validCall('sources.set', {override: {sourceId: 'bbc', topics: ['science']}}));
  assert.ok(!validCall('sources.set', {selected: 'nyt'}));
  assert.ok(!validCall('sources.set', {selected: ['../x']}));
  assert.ok(!validCall('sources.set', {override: {sourceId: 'bbc'}}));
  assert.ok(!validCall('sources.set', {override: {sourceId: 'BBC!', topics: null}}));
  assert.ok(validCall('sources.favicon', {sourceId: 'guardian'}));
  assert.ok(!validCall('sources.favicon', {}));
  assert.ok(validCall('today', {refresh: true}));
  assert.ok(!validCall('today', {refresh: 'yes'}));
  for (const a of ['articles.add', 'articles.resolve', 'articles.script', 'articles.extracted']) assert.ok(!validCall(a, {}), a + '는 셸만');
});

test('앱 안 브라우저 동작: 붙여 넣은 글·매체 id·정해진 버튼만', () => {
  assert.ok(validArticleControl('openArticle', 'https://www.bbc.com/news/articles/x'));
  assert.ok(validArticleControl('openArticle', 'Read this: bbc.com/news/x'));
  assert.ok(!validArticleControl('openArticle', '   '));
  assert.ok(!validArticleControl('openArticle', 'x'.repeat(4001)));
  assert.ok(!validArticleControl('openArticle', {url: 'https://x'}));
  assert.ok(validArticleControl('openSource', 'nyt'));
  assert.ok(!validArticleControl('openSource', 'https://evil.example'));
  assert.ok(validArticleControl('browser', 'extract'));
  assert.ok(!validArticleControl('browser', 'eval'));
  assert.ok(!validArticleControl('navigate', 'https://x'));
});

test('같은 기사 판별(www·끝 슬래시·쿼리 무시)과 UA', () => {
  assert.ok(sameArticle('https://www.nytimes.com/2026/11/30/a.html?smid=x', 'https://nytimes.com/2026/11/30/a.html'));
  assert.ok(sameArticle('https://bbc.com/news/x/', 'https://www.bbc.com/news/x'));
  assert.ok(!sameArticle('https://bbc.com/news/x', 'https://bbc.com/news/y'));
  assert.ok(!sameArticle('nope', 'https://bbc.com/'));
  assert.equal(modernUserAgent('Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) gloss-desktop-ui/0.1.0 Chrome/140.0.0.0 Electron/45.5.0 Safari/537.36'),
    'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36');
});
