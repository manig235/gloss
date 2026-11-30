// 책 문단 꾸밈(성경 절 번호·각주·시 줄)과 목차 계산을 실제 성경 자산으로 확인한다.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {parseBlock, decorate, labelAt, tocRows, bibleChapterOf} from '../src/bookText.ts';

const bible = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../../app/src/main/assets/bible');
const chapter = (id, n) => JSON.parse(fs.readFileSync(path.join(bible, 'text', `${id}.jsonl`), 'utf8').split('\n')[n - 1]);
const notes = (id, n) => JSON.parse(fs.readFileSync(path.join(bible, 'notes', `${id}.jsonl`), 'utf8').split('\n')[n - 1]);
// BibleText.parseChapter와 같이: 문단 extra = 블록 JSON에서 t를 빼고 b(블록 번호)를 더한 것.
const extraOf = (b, i) => { const o = {...b}; delete o.t; o.b = i; return JSON.stringify(o); };

test('창세기 1장: 절 번호는 글자 위치에, 글자는 그대로', () => {
  const blocks = chapter('GEN', 1);
  const i = blocks.findIndex(b => b.t?.startsWith('In the beginning'));
  const block = parseBlock(extraOf(blocks[i], i));
  assert.equal(block.kind, 'p');
  const d = decorate(blocks[i].t, block);
  assert.equal(d.verses.get(0), 1);
  for (const [o, v] of blocks[i].v) assert.equal(d.verses.get(o), v);
  assert.equal(d.lines, null);
  assert.ok(d.cuts.every(c => c >= 0 && c <= blocks[i].t.length));
});

test('창세기 1장 각주: 표시는 light,” 바로 뒤', () => {
  const blocks = chapter('GEN', 1);
  const n = notes('GEN', 1)[0];
  const text = blocks[n.b].t;
  const d = decorate(text, parseBlock(extraOf(blocks[n.b], n.b)), [{offset: n.o, label: 'a', id: 0}]);
  assert.deepEqual(d.notes.get(n.o).map(m => m.label), ['a']);
  assert.ok(text.slice(0, n.o).endsWith('light,”'));
  assert.ok(d.cuts.includes(n.o));
});

test('시편 23편: 시 줄마다 들여쓰기, 줄 맨 앞 각주는 빼고, 이어지는 절', () => {
  const blocks = chapter('PSA', 23);
  const b = blocks[2];
  const block = parseBlock(extraOf(b, 2));
  assert.equal(block.cont, 1);
  const lineStart = b.t.indexOf('\n') + 1;
  const d = decorate(b.t, block, [{offset: lineStart, label: 'a', id: 0}, {offset: 3, label: 'b', id: 1}]);
  assert.equal(d.lines.length, b.t.split('\n').length);
  assert.deepEqual(d.lines.map(l => l.indent), b.in);
  assert.equal(b.t.slice(d.lines[1].start, d.lines[1].end), 'I shall not want.');
  assert.ok(!d.notes.has(lineStart));
  assert.ok(d.notes.has(3));
  assert.equal(d.verses.get(43), 2);
  // 줄바꿈 글자는 따로 잘린다(그리지 않음).
  assert.ok(d.cuts.includes(lineStart - 1) && d.cuts.includes(lineStart));
});

test('소제목 단계', () => {
  const blocks = chapter('PSA', 1);
  const h = parseBlock(JSON.stringify({b: 0, k: 'h', l: blocks[0].l}));
  assert.equal(h.kind, 'h');
  assert.equal(h.level, 0);
  assert.equal(parseBlock('not json'), null);
  assert.equal(parseBlock(null), null);
});

test('장 이름·장 번호', () => {
  const labels = [[0, '서문'], [5, '1장'], [12, '2장']];
  assert.equal(labelAt(labels, 0), '서문');
  assert.equal(labelAt(labels, 11), '1장');
  assert.equal(labelAt(labels, 40), '2장');
  assert.equal(bibleChapterOf(30_004), 3);
});

test('단편집 목차: 편 아래 장은 펼쳐야, 검색은 편·장 제목', () => {
  const parts = [{id: 1, title: 'The Gift of the Magi'}, {id: 2, title: 'The Ransom of Red Chief'}];
  const chs = [
    {index: 0, title: 'Preface', partId: null, ready: true, read: false},
    {index: 1, title: 'The Gift of the Magi', partId: 1, ready: true, read: true},
    {index: 2, title: 'I', partId: 2, ready: true, read: false},
    {index: 3, title: 'II', partId: 2, ready: false, read: false},
  ];
  assert.deepEqual(tocRows(parts, chs, '', new Set()).map(r => r.key), ['ch-0', 'part-1', 'part-2']);
  assert.deepEqual(tocRows(parts, chs, '', new Set([2])).map(r => r.key), ['ch-0', 'part-1', 'part-2', 'ch-2', 'ch-3']);
  assert.deepEqual(tocRows(parts, chs, 'ransom', new Set()).map(r => r.key), ['part-2', 'ch-2', 'ch-3']);
  assert.deepEqual(tocRows([], chs, '', new Set()).length, 4);
});
