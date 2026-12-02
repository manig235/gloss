// 셸 경계 검사: 렌더러 요청 허용 목록·값 모양, 로그인 주소 제한, 업데이트 자산 고르기.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {validCall, isAuthLink, isExternalLink, parseGlossLink, ACTIONS, SHELL_ONLY} = require('../electron/validation.cjs');
const {pick, channel, newer} = require('../electron/updates.cjs');

test('허용한 요청만', () => {
  assert.ok(validCall('app.state', {}));
  assert.ok(validCall('reader.word', {readerId: '123e4567-e89b-12d3-a456-426614174000', paragraph: 1, start: 3, end: 9, phrase: true}));
  assert.ok(!validCall('vocab.import', {text: '{}'}), '파일 내용은 셸만 보낸다');
  assert.ok(!validCall('articles.add', {url: 'https://x'}), '기사 저장은 셸만');
  assert.ok(!validCall('reader.word', {readerId: '../x', paragraph: 1, start: 1, end: 2}));
  assert.ok(!validCall('reader.word', {readerId: '123e4567-e89b-12d3-a456-426614174000', paragraph: -1, start: 1, end: 2}));
  assert.ok(!validCall('reader.word', {readerId: '123e4567-e89b-12d3-a456-426614174000', paragraph: 0, start: 5, end: 5}));
  assert.ok(!validCall('app.state', {id: 3}), '응답 번호는 셸이 정한다');
  assert.ok(!validCall('settings.set', {settings: {homeTab: 3}}));
  assert.ok(validCall('settings.set', {settings: {model: null, homeTab: 1}}));
  assert.ok(!validCall('review.submit', {typed: 'x'.repeat(501)}));
  // 복습 "알아요"·되돌리기, 단어장 설정(자동 추가·하루 새 단어).
  assert.ok(validCall('review.known', {}));
  assert.ok(validCall('review.undoKnown', {}));
  assert.ok(validCall('settings.set', {settings: {autoAdd: false, newPerDay: 0}}));
  assert.ok(!validCall('settings.set', {settings: {autoAdd: 'yes'}}));
  assert.ok(!validCall('settings.set', {settings: {newPerDay: -1}}));
  assert.ok(!validCall('settings.set', {settings: {newPerDay: 10000}}));
});

test('로그인은 auth.openai.com https만, 외부 링크는 https만', () => {
  assert.ok(isAuthLink('https://auth.openai.com/oauth/authorize?x=1'));
  assert.ok(!isAuthLink('https://auth.openai.com.evil.example/'));
  assert.ok(!isAuthLink('http://auth.openai.com/'));
  assert.ok(isExternalLink('https://www.nytimes.com/2026/a.html'));
  assert.ok(!isExternalLink('file:///etc/passwd'));
  assert.ok(!isExternalLink('https://user:pw@example.com/'));
});

test('업데이트: 이 OS 태그의 업로드된 정확한 자산만', () => {
  const win = channel('win32', 'x64'), mac = channel('darwin', 'arm64');
  const asset = (tag, name, state = 'uploaded') => ({name, state, browser_download_url: `https://github.com/manig235/gloss/releases/download/${tag}/${name}`});
  const releases = [
    {tag_name: 'v0.3.0', assets: [asset('v0.3.0', 'gloss-v0.3.0.apk')]},
    {tag_name: 'windows-v0.2.0', assets: [asset('windows-v0.2.0', 'gloss-windows-x64-v0.2.0.zip')]},
    {tag_name: 'windows-v0.3.0', assets: [asset('windows-v0.3.0', 'gloss-windows-x64-v0.3.0.zip', 'starter')]},
    {tag_name: 'windows-v0.2.5', draft: true, assets: [asset('windows-v0.2.5', 'gloss-windows-x64-v0.2.5.zip')]},
    {tag_name: 'mac-v0.2.1', assets: [asset('mac-v0.2.1', 'gloss-mac-arm64-v0.2.1.dmg')]},
  ];
  assert.equal(pick(releases, '0.1.0', win).version, '0.2.0');
  assert.equal(pick(releases, '0.2.0', win), null);
  assert.equal(pick(releases, '0.1.0', mac).version, '0.2.1');
  assert.equal(pick(releases, '0.1.0', channel('darwin', 'x64')), null, 'Intel Mac은 x64 dmg만');
  const both = [{tag_name: 'mac-v0.3.0', assets: [asset('mac-v0.3.0', 'gloss-mac-arm64-v0.3.0.dmg'), asset('mac-v0.3.0', 'gloss-mac-x64-v0.3.0.dmg')]}];
  assert.match(pick(both, '0.1.0', channel('darwin', 'x64')).url, /gloss-mac-x64-v0\.3\.0\.dmg$/);
  assert.match(pick(both, '0.1.0', mac).url, /gloss-mac-arm64-v0\.3\.0\.dmg$/);
  assert.equal(pick(both, '0.1.0', win), null, 'Mac 태그는 Windows에 안 보인다');
  assert.equal(channel('linux', 'x64'), null);
  assert.ok(newer('0.10.0', '0.9.9'));
});

test('책 요청: slug·권 코드·모드 모양', () => {
  const rid = '123e4567-e89b-12d3-a456-426614174000';
  assert.ok(validCall('books.open', {slug: 'a-a-milne/winnie-the-pooh', chapter: 2, paragraph: 0}));
  assert.ok(validCall('books.open', {slug: 'lewis-carroll/alices-adventures-in-wonderland/john-tenniel'}));
  assert.ok(validCall('books.open', {slug: 'bsb/GEN'}));
  assert.ok(validCall('books.download', {slug: 'o-henry/short-fiction'}));
  assert.ok(!validCall('books.download', {slug: '../../etc/passwd'}));
  assert.ok(!validCall('books.download', {slug: 'https://evil.example/x.epub'}));
  assert.ok(!validCall('books.open', {slug: 'bsb/GEN', chapter: -1}));
  assert.ok(validCall('books.mode', {readerId: rid, mode: 'continuous'}));
  assert.ok(!validCall('books.mode', {readerId: rid, mode: 'scroll'}));
  assert.ok(validCall('bible.notes', {code: '1CO', chapter: 13}));
  assert.ok(!validCall('bible.notes', {code: 'gen;', chapter: 1}));
  assert.ok(validCall('bible.locate', {code: 'PSA', chapter: 23, verse: 1}));
  assert.ok(validCall('settings.set', {settings: {showBibleNotes: false}}));
  assert.ok(!validCall('settings.set', {settings: {showBibleNotes: 'no'}}));
});

test('gloss:// 링크: 보낸 글·기사 주소만, 모양 검사', () => {
  const text = 'Officials ruled out a ceasefire.\n\nThe strikes caused collateral damage.';
  assert.deepStrictEqual(parseGlossLink('gloss://text?t=' + encodeURIComponent(text)), {kind: 'text', text, cut: false});
  assert.strictEqual(parseGlossLink('gloss://text?t=Hi+there&cut=1').cut, true);
  // 제어문자는 빼고(줄바꿈은 남김), 2만 자까지.
  assert.deepStrictEqual(parseGlossLink('gloss://text?t=' + encodeURIComponent('A\u0007B\r\nC')), {kind: 'text', text: 'AB\nC', cut: false});
  assert.strictEqual(parseGlossLink('gloss://text?t=' + encodeURIComponent('x'.repeat(30000))).text.length, 20000);
  assert.strictEqual(parseGlossLink('gloss://text?t=' + encodeURIComponent(' 123 !! ')), null, '글자가 없다');
  assert.deepStrictEqual(parseGlossLink('gloss://open?url=' + encodeURIComponent('https://www.nytimes.com/2026/12/01/a.html')), {kind: 'open', url: 'https://www.nytimes.com/2026/12/01/a.html'});
  for (const bad of ['javascript:alert(1)', 'file:///etc/passwd', 'https://user:pw@evil.example/', 'not a url']) {
    assert.strictEqual(parseGlossLink('gloss://open?url=' + encodeURIComponent(bad)), null, bad);
  }
  for (const bad of ['gloss://evil?t=hi', 'https://example.com', 'gloss://text', '--flag', null, 'gloss://text?t=' + 'a'.repeat(100001)]) {
    assert.strictEqual(parseGlossLink(bad), null, String(bad).slice(0, 40));
  }
});

test('뜻 창 요청: 화면은 지금 창 key와 함께, 여는 것은 셸만', () => {
  for (const action of ['quick.askAi', 'quick.retry', 'quick.add', 'quick.remove', 'quick.close']) {
    assert.ok(validCall(action, {key: 1}), action);
    assert.ok(validCall(action, {key: 9007199254740991}), action + ' 큰 key');
    assert.ok(!validCall(action, {}), action + ' key 없음');
    for (const key of [0, -1, 1.5, '1', null]) assert.ok(!validCall(action, {key}), `${action} key=${key}`);
    assert.ok(!validCall(action, {key: 1, text: 'mitigate'}), action + ' 다른 값');
  }
  // 보낸 글로 뜻 창을 여는 것은 셸만(받은 gloss://text). 화면이 아무 글이나 AI로 보내지 못하게.
  assert.ok(!validCall('quick.open', {text: 'mitigate'}));
  assert.ok(SHELL_ONLY.has('quick.open'));
  assert.ok(!ACTIONS.has('quick.open'));
});

// 화면 코드가 보내는 요청 이름이 모두 허용 목록에 있어야 한다(목록에서 빠지면 실제 앱에서 Denied — 예전 review.known).
test('화면이 보내는 요청은 모두 허용 목록에', () => {
  const src = path.join(__dirname, '../src');
  const files = fs.readdirSync(src, {recursive: true}).filter(f => /\.tsx?$/.test(f)).map(f => fs.readFileSync(path.join(src, f), 'utf8'));
  const sent = new Set();
  // call('…'), call<T>('…'), 읽기·뜻 창의 send('…'), 복습의 run('review.…'). (단어장 run('exportCsv')는 셸 control이라 점 없는 이름은 뺀다.)
  const pattern = /\b(call|send|run)\s*(?:<(?:[^<>]|<[^<>]*>)*>)?\(\s*'([^']+)'/g;
  for (const text of files) for (const m of text.matchAll(pattern)) if (m[1] !== 'run' || m[2].includes('.')) sent.add(m[2]);
  assert.ok(sent.size > 40, `찾은 요청 ${sent.size}개`);
  for (const name of ['quick.add', 'quick.remove', 'quick.close', 'quick.retry', 'review.known', 'review.undoKnown']) assert.ok(sent.has(name), name + '을 화면에서 찾지 못함');
  const missing = [...sent].filter(name => !ACTIONS.has(name));
  assert.deepStrictEqual(missing, [], '허용 목록에 없는 요청');
});
