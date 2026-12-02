// 확장이 만드는 gloss:// 링크: 길이(Windows 바깥 앱 링크 2,048자), 자르기, 그리고 PC 앱(validation.cjs)이 그대로 읽는지.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {MAX_LINK, cleanText, openLink, textLink} from './link.js';

const {parseGlossLink} = createRequire(import.meta.url)('../desktop/ui/electron/validation.cjs');

test('짧은 글: 그대로 보내고 앱이 같은 글로 읽는다', () => {
  const text = "Officials ruled out a ceasefire.\n\nThe strikes caused “collateral damage,” officials said.";
  const link = textLink(text);
  assert.ok(link.startsWith('gloss://text?t='));
  assert.ok(!link.includes('%20'), '공백은 +로(더 많이 담으려고)');
  assert.deepEqual(parseGlossLink(link), {kind: 'text', text, cut: false});
});

test('단어·짧은 구도 그대로 보낸다(앱이 뜻 창으로 연다)', () => {
  for (const text of ['eroded', 'take into account', '“collateral damage,”']) {
    assert.deepEqual(parseGlossLink(textLink(text)), {kind: 'text', text, cut: false}, text);
  }
});

test('정리: 제어문자 빼고 빈 줄은 하나로, 글자 없으면 null', () => {
  assert.equal(cleanText('A\u0007B\r\n\r\n\r\n\r\nC  \nD'), 'AB\n\nC\nD');
  assert.equal(textLink(' 123 !! '), null);
  assert.equal(textLink(null), null);
});

test('긴 글: 링크가 2,000자 안, 문장 끝에서 자르고 cut=1', () => {
  const sentence = 'The council reached a tentative compromise after weeks of acrimonious debate. ';
  const text = sentence.repeat(80).trim();
  const link = textLink(text);
  assert.ok(link.length <= MAX_LINK, `${link.length}`);
  assert.ok(link.endsWith('&cut=1'));
  const got = parseGlossLink(link);
  assert.equal(got.cut, true);
  assert.ok(text.startsWith(got.text));
  assert.ok(got.text.endsWith('debate.'), got.text.slice(-30));
  assert.ok(got.text.length > 1500, `${got.text.length}자는 담는다`);
});

test('긴 글 끝의 이모지·한글도 깨지지 않는다', () => {
  const text = ('word '.repeat(390) + '😀한글').repeat(3);
  const link = textLink(text);
  assert.ok(link.length <= MAX_LINK);
  assert.doesNotThrow(() => decodeURIComponent(link.slice('gloss://text?t='.length).replace(/&cut=1$/, '')));
  assert.equal(parseGlossLink(link).kind, 'text');
});

test('기사 주소: http/https만, 계정 정보·너무 긴 주소는 보내지 않는다', () => {
  const url = 'https://www.nytimes.com/2026/12/01/world/asia/x.html?smid=share';
  assert.deepEqual(parseGlossLink(openLink(url)), {kind: 'open', url});
  for (const bad of ['javascript:alert(1)', 'chrome://settings', 'file:///C:/x', 'https://u:p@x.com/', 'not a url', 'https://x.com/' + 'a'.repeat(3000)]) {
    assert.equal(openLink(bad), null, bad.slice(0, 30));
  }
});
